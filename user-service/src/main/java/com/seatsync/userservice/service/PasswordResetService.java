package com.seatsync.userservice.service;

import com.seatsync.userservice.dto.PasswordResetEvent;
import com.seatsync.userservice.model.PasswordResetToken;
import com.seatsync.userservice.model.User;
import com.seatsync.userservice.model.UserActivity;
import com.seatsync.userservice.repository.PasswordResetTokenRepository;
import com.seatsync.userservice.repository.UserActivityRepository;
import com.seatsync.userservice.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final Duration LINK_LIFETIME = Duration.ofMinutes(15);
    private static final Pattern LINK_TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final UserActivityRepository activities;
    private final PasswordEncoder passwordEncoder;
    private final KafkaTemplate<String, Object> kafka;
    private final TransactionTemplate transaction;

    public PasswordResetService(UserRepository users, PasswordResetTokenRepository tokens,
                                UserActivityRepository activities, PasswordEncoder passwordEncoder,
                                KafkaTemplate<String, Object> kafka, PlatformTransactionManager manager) {
        this.users = users;
        this.tokens = tokens;
        this.activities = activities;
        this.passwordEncoder = passwordEncoder;
        this.kafka = kafka;
        this.transaction = new TransactionTemplate(manager);
    }

    @Async("passwordResetExecutor")
    public void requestReset(String email) {
        try {
            PasswordResetEvent event = transaction.execute(status ->
                    users.lockByEmail(email).map(this::issueLink).orElse(null));
            if (event == null) return;
            kafka.send("password-resets", event).whenComplete((result, failure) -> {
                if (failure != null) log.warn("Could not publish a password reset email: {}", failure.getClass().getSimpleName());
            });
        } catch (RuntimeException failure) {
            log.warn("Could not prepare a password reset email: {}", failure.getClass().getSimpleName());
        }
    }

    private PasswordResetEvent issueLink(User user) {
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        Instant expiresAt = Instant.now().plus(LINK_LIFETIME);
        tokens.save(new PasswordResetToken(digest(token), user.getId(), expiresAt));
        activities.save(new UserActivity(user.getEmail(), "PASSWORD_RESET_INITIATED"));
        return new PasswordResetEvent(user.getEmail(), user.getName(), token, expiresAt.toEpochMilli());
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        if (!LINK_TOKEN.matcher(token).matches()) throw invalidLink();
        String tokenDigest = digest(token);
        Long userId = tokens.findOwner(tokenDigest).orElseThrow(PasswordResetService::invalidLink);

        // Every reset for this account takes the same lock before rechecking the credential.
        User user = users.lockById(userId).orElseThrow(PasswordResetService::invalidLink);
        tokens.findById(tokenDigest).filter(link -> link.isActiveAt(Instant.now()))
                .orElseThrow(PasswordResetService::invalidLink);

        user.setPassword(passwordEncoder.encode(newPassword));
        tokens.revokeForUser(userId);
        activities.save(new UserActivity(user.getEmail(), "PASSWORD_RESET_COMPLETED"));
    }

    @Scheduled(fixedDelayString = "${seatsync.password-reset.cleanup-delay-ms:3600000}")
    public void cleanUpExpiredLinks() {
        tokens.removeExpired(Instant.now());
    }

    private static IllegalArgumentException invalidLink() {
        return new IllegalArgumentException("This reset link is invalid or has expired. Request a new link.");
    }

    private static String digest(String token) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Required password reset digest is unavailable.", ex);
        }
    }
}
