package com.seatsync.userservice.service;

import com.seatsync.userservice.dto.AuthResponse;
import com.seatsync.userservice.model.User;
import com.seatsync.userservice.model.UserActivity;
import com.seatsync.userservice.model.UserSession;
import com.seatsync.userservice.repository.UserActivityRepository;
import com.seatsync.userservice.repository.UserRepository;
import com.seatsync.userservice.repository.UserSessionRepository;
import com.seatsync.userservice.security.JwtTokenProvider;
import com.seatsync.userservice.security.SessionAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class UserSessionService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern REFRESH_TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final UserSessionRepository sessions;
    private final UserRepository users;
    private final UserActivityRepository activities;
    private final SessionAccess access;
    private final JwtTokenProvider jwt;
    private final Duration lifetime;

    public UserSessionService(UserSessionRepository sessions, UserRepository users, UserActivityRepository activities,
                              SessionAccess access, JwtTokenProvider jwt,
                              @Value("${jwt.refreshExpiration}") long sessionLifetimeMs) {
        this.sessions = sessions;
        this.users = users;
        this.activities = activities;
        this.access = access;
        this.jwt = jwt;
        this.lifetime = Duration.ofMillis(sessionLifetimeMs);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuthResponse start(User user) {
        UUID id = UUID.randomUUID();
        String refresh = newToken();
        Instant expiry = Instant.now().plus(lifetime);
        var session = sessions.save(new UserSession(id, user.getId(), digest(refresh), expiry));
        access.activate(user.getId(), id, lifetime);
        return response(user, session, refresh);
    }

    @Transactional
    public AuthResponse refresh(String refresh, String sessionId) {
        var credential = loadCredential(refresh, sessionId);
        String replacement = newToken();
        credential.session().rotate(digest(replacement));
        return response(credential.user(), credential.session(), replacement);
    }

    @Transactional
    public void logout(String refresh, String sessionId) {
        var credential = loadCredential(refresh, sessionId);
        var session = credential.session();
        access.revoke(session.getUserId(), List.of(session.getId()));
        sessions.delete(session);
        activities.save(new UserActivity(credential.user().getEmail(), "LOGOUT"));
    }

    // Caller holds the user row lock. Revocation fails closed if the database write later rolls back.
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeAll(Long userId) {
        List<UserSession> owned = sessions.findByUserId(userId);
        access.revoke(userId, owned.stream().map(UserSession::getId).toList());
        sessions.deleteAllInBatch(owned);
    }

    @Scheduled(fixedDelayString = "${seatsync.session.cleanup-delay-ms:3600000}")
    public void cleanUpExpiredSessions() {
        sessions.removeExpired(Instant.now());
    }

    private Credential loadCredential(String token, String sessionId) {
        if (sessionId == null || token == null || !REFRESH_TOKEN.matcher(token).matches()) throw invalidSession();
        String digest = digest(token);
        Long userId = sessions.findOwner(digest).orElseThrow(UserSessionService::invalidSession);
        User user = users.lockById(userId).orElseThrow(UserSessionService::invalidSession);
        UserSession session = sessions.findByRefreshDigest(digest).filter(candidate -> userId.equals(candidate.getUserId())
                && candidate.getId().toString().equals(sessionId)
                && candidate.getExpiresAt().isAfter(Instant.now())).orElseThrow(UserSessionService::invalidSession);
        if (!access.isActive(userId, session.getId())) throw invalidSession();
        return new Credential(user, session);
    }

    private AuthResponse response(User user, UserSession session, String refresh) {
        AuthResponse response = AuthResponse.builder()
                .accessToken(jwt.generateAccessToken(user, session.getId(), session.getExpiresAt()))
                .refreshToken(refresh).tokenType("Bearer").id(user.getId()).name(user.getName())
                .email(user.getEmail()).role(user.getRole().name()).build();
        response.setSessionId(session.getId().toString());
        response.setSessionExpiresAt(session.getExpiresAt());
        return response;
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Required session digest is unavailable.", ex);
        }
    }

    private static ResponseStatusException invalidSession() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to continue.");
    }

    private record Credential(User user, UserSession session) {}
}
