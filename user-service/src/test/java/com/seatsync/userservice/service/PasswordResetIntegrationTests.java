package com.seatsync.userservice.service;

import com.seatsync.userservice.config.JpaConfig;
import com.seatsync.userservice.dto.PasswordResetEvent;
import com.seatsync.userservice.model.Role;
import com.seatsync.userservice.model.User;
import com.seatsync.userservice.repository.PasswordResetTokenRepository;
import com.seatsync.userservice.repository.PasswordResetDeliveryRepository;
import com.seatsync.userservice.repository.UserActivityRepository;
import com.seatsync.userservice.repository.UserRepository;
import com.seatsync.userservice.repository.UserSessionRepository;
import com.seatsync.userservice.security.JwtTokenProvider;
import com.seatsync.userservice.security.SessionAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("integration")
@Testcontainers
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, PasswordResetService.class, PasswordResetOutboxPublisher.class, UserSessionService.class,
        JwtTokenProvider.class,
        PasswordResetIntegrationTests.EncoderConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PasswordResetIntegrationTests {
    private static final String EMAIL = "registered@example.test";

    @Container
    private static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
        byte[] signingKey = new byte[32];
        new SecureRandom().nextBytes(signingKey);
        properties.add("jwt.secret", () -> Base64.getEncoder().encodeToString(signingKey));
    }

    @TestConfiguration
    static class EncoderConfig {
        @Bean
        PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder(4);
        }
    }

    @Autowired
    private PasswordResetService reset;
    @Autowired
    private PasswordResetOutboxPublisher publisher;
    @Autowired
    private PasswordResetDeliveryRepository deliveries;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager manager;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordResetTokenRepository tokens;
    @Autowired
    private UserActivityRepository activities;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private UserSessionService sessions;
    @Autowired
    private UserSessionRepository sessionRecords;
    @MockBean
    private SessionAccess sessionAccess;
    @MockBean
    private KafkaTemplate<String, Object> kafka;

    @BeforeEach
    void createAccount() {
        deliveries.deleteAllInBatch();
        sessionRecords.deleteAllInBatch();
        tokens.deleteAllInBatch();
        activities.deleteAllInBatch();
        users.deleteAllInBatch();
        users.saveAndFlush(User.builder().name("Customer").email(EMAIL).role(Role.USER)
                .password(passwordEncoder.encode("originalPassword")).build());
    }

    @Test
    void unknownEmailDoesNotCreateOrPublishAResetLink() {
        reset.requestReset("unknown@example.test");
        assertEquals(1, deliveries.count());
        publisher.publishDue();

        assertEquals(0, deliveries.count());
        assertEquals(0, tokens.count());
        verify(kafka, never()).send(eq("password-resets"), any());
    }

    @Test
    void queuedResetSurvivesKafkaFailureAndANewPublisherCanDeliverIt() {
        when(kafka.send(eq("password-resets"), any()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Broker unavailable")))
                .thenReturn(CompletableFuture.completedFuture(null));
        reset.requestReset(EMAIL);
        verify(kafka, never()).send(eq("password-resets"), any());
        assertEquals(1, deliveries.count());

        Instant attemptedAt = Instant.now();
        publisher.publishDue();
        assertEquals(1, deliveries.count());
        assertTrue(deliveries.findTop10ByPublishAfterLessThanEqualOrderByPublishAfterAscIdAsc(
                attemptedAt.plusSeconds(4)).isEmpty());
        jdbc.update("update password_reset_outbox set publish_after = current_timestamp");
        var restartedPublisher = new PasswordResetOutboxPublisher(deliveries, users, reset, kafka, manager);
        restartedPublisher.publishDue();

        assertEquals(0, deliveries.count());
        var messages = ArgumentCaptor.forClass(PasswordResetEvent.class);
        verify(kafka, times(2)).send(eq("password-resets"), messages.capture());
        var sent = messages.getValue();
        assertNotEquals(messages.getAllValues().get(0).getToken(), sent.getToken());
        assertTrue(Instant.ofEpochMilli(sent.getExpiresAtEpochMillis()).isAfter(Instant.now()));
        reset.resetPassword(sent.getToken(), "recoveredPassword");
        assertTrue(passwordEncoder.matches("recoveredPassword", users.findByEmail(EMAIL).orElseThrow().getPassword()));
    }

    @Test
    void skipsAnOlderQueuedRequestAfterAnotherLinkAlreadyResetThePassword() {
        String token = createLink();
        reset.requestReset(EMAIL);
        reset.resetPassword(token, "updatedPassword");

        publisher.publishDue();

        verify(kafka, times(1)).send(eq("password-resets"), any());
        assertEquals(0, deliveries.count());
        assertEquals(0, tokens.count());
    }

    @Test
    void concurrentUseOfOneLinkChangesThePasswordOnlyOnce() throws Exception {
        String sibling = createLink();
        String token = createLink();
        assertNotEquals(sibling, token);
        assertEquals(2, tokens.count());

        var start = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> tryReset(start, token, "firstPassword"));
            var second = workers.submit(() -> tryReset(start, token, "secondPassword"));
            start.countDown();
            boolean firstWon = first.get(15, TimeUnit.SECONDS);
            boolean secondWon = second.get(15, TimeUnit.SECONDS);

            assertNotEquals(firstWon, secondWon);
            assertThrows(IllegalArgumentException.class, () -> reset.resetPassword(token, "replayedPassword"));
            assertThrows(IllegalArgumentException.class, () -> reset.resetPassword(sibling, "previousLinkPassword"));
            assertTrue(passwordEncoder.matches(firstWon ? "firstPassword" : "secondPassword",
                    users.findByEmail(EMAIL).orElseThrow().getPassword()));
            assertEquals(0, tokens.count());
            assertEquals(1, activities.findByEmailOrderByTimestampDesc(EMAIL).stream()
                    .filter(activity -> "PASSWORD_RESET_COMPLETED".equals(activity.getActivityType())).count());
        } finally {
            workers.shutdownNow();
        }
    }

    private boolean tryReset(CountDownLatch start, String token, String password) throws InterruptedException {
        assertTrue(start.await(5, TimeUnit.SECONDS));
        try {
            reset.resetPassword(token, password);
            return true;
        } catch (IllegalArgumentException usedLink) {
            assertTrue(usedLink.getMessage().contains("invalid or has expired"));
            return false;
        }
    }

    private String createLink() {
        when(kafka.send(eq("password-resets"), any())).thenReturn(CompletableFuture.completedFuture(null));
        reset.requestReset(EMAIL);
        publisher.publishDue();
        var messages = ArgumentCaptor.forClass(PasswordResetEvent.class);
        verify(kafka, atLeastOnce()).send(eq("password-resets"), messages.capture());
        return messages.getValue().getToken();
    }

    @Test
    void refreshRotatesTheCredentialAndLogoutRevokesTheSession() {
        var initial = startSession();
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> sessions.refresh(initial.getRefreshToken(), "other-session")).getStatusCode());
        var rotated = sessions.refresh(initial.getRefreshToken(), initial.getSessionId());
        assertEquals(initial.getSessionId(), rotated.getSessionId());
        assertNotEquals(initial.getRefreshToken(), rotated.getRefreshToken());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> sessions.refresh(initial.getRefreshToken(), initial.getSessionId())).getStatusCode());

        sessions.logout(rotated.getRefreshToken(), rotated.getSessionId());

        verify(sessionAccess).revoke(initial.getId(), List.of(UUID.fromString(initial.getSessionId())));
        assertEquals(0, sessionRecords.count());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> sessions.refresh(rotated.getRefreshToken(), rotated.getSessionId())).getStatusCode());
    }

    @Test
    void passwordResetRevokesEverySession() {
        var first = startSession();
        var second = startSession();
        String token = createLink();

        reset.resetPassword(token, "newPassword");

        verify(sessionAccess).revoke(eq(first.getId()), org.mockito.ArgumentMatchers.argThat(ids ->
                ids.containsAll(List.of(UUID.fromString(first.getSessionId()), UUID.fromString(second.getSessionId())))));
        assertEquals(0, sessionRecords.count());
        assertThrows(ResponseStatusException.class, () -> sessions.refresh(first.getRefreshToken(), first.getSessionId()));
        assertThrows(ResponseStatusException.class, () -> sessions.refresh(second.getRefreshToken(), second.getSessionId()));
    }

    private com.seatsync.userservice.dto.AuthResponse startSession() {
        when(sessionAccess.isActive(any(), any())).thenReturn(true);
        return new TransactionTemplate(manager).execute(status ->
                sessions.start(users.lockByEmail(EMAIL).orElseThrow()));
    }
}
