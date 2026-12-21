package com.seatsync.notificationservice.service;

import com.seatsync.notificationservice.consumer.NotificationConsumer;
import com.seatsync.notificationservice.dto.PasswordResetEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Duration;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PasswordResetDeliveryTests {
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final NotificationConsumer consumer = new NotificationConsumer(
            new NotificationService(mail, new PasswordResetLinkFactory("https://app.example.test")));

    @Test
    void retriesSmtpFailureAndAcknowledgesSuccessfulDelivery() {
        doThrow(new MailSendException("Temporary SMTP failure")).doNothing()
                .when(mail).send(any(SimpleMailMessage.class));
        var record = resetRecord(Instant.now().plusSeconds(120));
        var first = mock(Acknowledgment.class);
        var retry = mock(Acknowledgment.class);

        consumer.consumePasswordReset(record, first);
        consumer.consumePasswordReset(record, retry);

        verify(first).nack(Duration.ofSeconds(5));
        verify(first, never()).acknowledge();
        verify(retry).acknowledge();
        verify(mail, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void acknowledgesExpiredLinksWithoutSendingThem() {
        var acknowledgment = mock(Acknowledgment.class);

        consumer.consumePasswordReset(resetRecord(Instant.now().minusSeconds(1)), acknowledgment);

        verify(acknowledgment).acknowledge();
        verifyNoInteractions(mail);
    }

    private ConsumerRecord<String, PasswordResetEvent> resetRecord(Instant expiry) {
        var event = new PasswordResetEvent();
        event.setEmail("customer@example.test");
        event.setUserName("Customer");
        event.setToken("test-reset-token");
        event.setExpiresAtEpochMillis(expiry.toEpochMilli());
        return new ConsumerRecord<>("password-resets", 0, 0L, null, event);
    }
}
