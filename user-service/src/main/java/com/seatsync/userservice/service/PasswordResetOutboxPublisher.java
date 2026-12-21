package com.seatsync.userservice.service;

import com.seatsync.userservice.dto.PasswordResetEvent;
import com.seatsync.userservice.model.PasswordResetDelivery;
import com.seatsync.userservice.model.User;
import com.seatsync.userservice.repository.PasswordResetDeliveryRepository;
import com.seatsync.userservice.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class PasswordResetOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetOutboxPublisher.class);
    private static final Duration LEASE = Duration.ofSeconds(30);

    private final PasswordResetDeliveryRepository deliveries;
    private final UserRepository users;
    private final PasswordResetService reset;
    private final KafkaTemplate<String, Object> kafka;
    private final TransactionTemplate transactions;

    public PasswordResetOutboxPublisher(PasswordResetDeliveryRepository deliveries, UserRepository users,
                                        PasswordResetService reset, KafkaTemplate<String, Object> kafka,
                                        PlatformTransactionManager manager) {
        this.deliveries = deliveries;
        this.users = users;
        this.reset = reset;
        this.kafka = kafka;
        this.transactions = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelayString = "${seatsync.password-reset.publish-delay-ms:5000}")
    public void publishDue() {
        var due = deliveries.findTop10ByPublishAfterLessThanEqualOrderByPublishAfterAscIdAsc(Instant.now());
        for (PasswordResetDelivery delivery : due) {
            try {
                publish(delivery.getId());
            } catch (RuntimeException ex) {
                log.warn("Could not process password reset outbox item {}: {}", delivery.getId(),
                        ex.getClass().getSimpleName());
            }
            if (Thread.currentThread().isInterrupted()) return;
        }
    }

    private void publish(Long id) {
        Dispatch dispatch = transactions.execute(status -> claim(id));
        if (dispatch == null) return;
        try {
            kafka.send("password-resets", dispatch.event()).get(12, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            // Keep the lease until it expires so another worker can resume after shutdown.
            Thread.currentThread().interrupt();
            return;
        } catch (ExecutionException | TimeoutException | RuntimeException ex) {
            finish(id, dispatch.leaseId(), false);
            log.warn("Password reset outbox item {} will retry after a Kafka failure: {}", id,
                    ex.getClass().getSimpleName());
            return;
        }
        finish(id, dispatch.leaseId(), true);
    }

    private Dispatch claim(Long id) {
        PasswordResetDelivery delivery = deliveries.lockById(id).orElse(null);
        Instant now = Instant.now();
        if (delivery == null || !delivery.isDue(now)) return null;

        User user = users.lockByEmail(delivery.getEmail()).orElse(null);
        if (user == null || (user.getPasswordResetAt() != null
                && !delivery.getRequestedAt().isAfter(user.getPasswordResetAt()))) {
            deliveries.delete(delivery);
            return null;
        }

        // Commit a fresh link's digest before handing its credential to Kafka.
        PasswordResetEvent event = reset.issueLink(user);
        return new Dispatch(delivery.claim(Instant.now(), LEASE), event);
    }

    private void finish(Long id, UUID leaseId, boolean published) {
        transactions.executeWithoutResult(status ->
                deliveries.lockById(id).filter(delivery -> delivery.ownsLease(leaseId)).ifPresent(delivery -> {
                    if (published) deliveries.delete(delivery);
                    else delivery.retryLater(Instant.now());
                }));
    }

    private record Dispatch(UUID leaseId, PasswordResetEvent event) {}
}
