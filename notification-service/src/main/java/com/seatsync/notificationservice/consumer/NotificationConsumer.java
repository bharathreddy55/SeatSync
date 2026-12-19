package com.seatsync.notificationservice.consumer;

import com.seatsync.notificationservice.dto.BookingNotificationEvent;
import com.seatsync.notificationservice.dto.PasswordResetEvent;
import com.seatsync.notificationservice.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;
import java.time.Duration;

@Service
public class NotificationConsumer {
    private static final Logger log = LoggerFactory.getLogger(NotificationConsumer.class);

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
    public void consumePasswordReset(PasswordResetEvent event, Acknowledgment acknowledgment) {
        try {
            notificationService.sendPasswordResetEmail(event);
            acknowledgment.acknowledge();
        } catch (Exception e) {
            // Do not acknowledge to allow Kafka to retry
        }
    }
}
