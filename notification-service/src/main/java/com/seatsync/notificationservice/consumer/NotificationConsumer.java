package com.seatsync.notificationservice.consumer;

import com.seatsync.notificationservice.dto.BookingNotificationEvent;
import com.seatsync.notificationservice.dto.PasswordResetEvent;
import com.seatsync.notificationservice.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;

@Service
public class NotificationConsumer {
    private static final Logger log = LoggerFactory.getLogger(NotificationConsumer.class);
    private static final Duration LEGACY_RESET_LIFETIME = Duration.ofMinutes(15);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

    private final NotificationService notificationService;

    public NotificationConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = "booking-confirmations-v1", groupId = "notification-group")
    public void consumeBookingNotification(BookingNotificationEvent event, Acknowledgment acknowledgment) {
        try {
            notificationService.sendNotification(event);
            acknowledgment.acknowledge();
        } catch (Exception e) {
            log.warn("Will retry confirmation email for booking {}: {}",
                    event.getBookingId(), e.getClass().getSimpleName());
            acknowledgment.nack(Duration.ofSeconds(5));
        }
    }

    @KafkaListener(topics = "password-resets", groupId = "notification-group")
    public void consumePasswordReset(ConsumerRecord<String, PasswordResetEvent> record, Acknowledgment acknowledgment) {
        var event = record.value();
        if (event == null || event.getToken() == null || event.getToken().isBlank()
                || event.getEmail() == null || event.getEmail().isBlank()) {
            log.warn("Skipping a password reset notification with missing information");
            acknowledgment.acknowledge();
            return;
        }
        Instant expiresAt = resetExpiry(event, record.timestamp());
        if (!expiresAt.isAfter(Instant.now())) {
            log.info("Skipping an expired password reset notification");
            acknowledgment.acknowledge();
            return;
        }
        try {
            notificationService.sendPasswordResetEmail(event);
        } catch (RuntimeException ex) {
            if (expiresAt.isAfter(Instant.now())) {
                log.warn("Will retry a password reset email: {}", ex.getClass().getSimpleName());
                acknowledgment.nack(RETRY_DELAY);
                return;
            }
            log.info("Password reset link expired during a delivery attempt");
        }
        acknowledgment.acknowledge();
    }

    private static Instant resetExpiry(PasswordResetEvent event, long recordTimestamp) {
        if (event.getExpiresAtEpochMillis() != null) {
            return Instant.ofEpochMilli(event.getExpiresAtEpochMillis());
        }
        return recordTimestamp < 0 ? Instant.EPOCH
                : Instant.ofEpochMilli(recordTimestamp).plus(LEGACY_RESET_LIFETIME);
    }
}
