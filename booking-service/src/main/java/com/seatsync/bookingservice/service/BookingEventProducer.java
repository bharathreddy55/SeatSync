package com.seatsync.bookingservice.service;

import com.seatsync.bookingservice.dto.BookingNotificationEvent;
import com.seatsync.bookingservice.model.BookingNotification;
import com.seatsync.bookingservice.repository.BookingNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.concurrent.TimeUnit;

@Service
public class BookingEventProducer {

    private static final Logger log = LoggerFactory.getLogger(BookingEventProducer.class);
    private static final String TOPIC = "booking-confirmations-v1";
    private final KafkaTemplate<String, BookingNotificationEvent> kafkaTemplate;
    private final BookingNotificationRepository notifications;
    private final RestTemplate restTemplate;
    private final TransactionTemplate transactionTemplate;

    public BookingEventProducer(KafkaTemplate<String, BookingNotificationEvent> kafkaTemplate,
                                BookingNotificationRepository notifications, RestTemplate restTemplate,
                                PlatformTransactionManager transactionManager) {
        this.kafkaTemplate = kafkaTemplate;
        this.notifications = notifications;
        this.restTemplate = restTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${seatsync.booking-notification.delay-ms:5000}")
    public void publishDue() {
        var due = notifications.findTop10ByPublishAfterLessThanEqualOrderByPublishAfterAscBookingIdAsc(Instant.now());
        for (BookingNotification notification : due) {
            try {
                transactionTemplate.executeWithoutResult(status -> publish(notification.getBookingId()));
            } catch (RuntimeException ex) {
                log.warn("Could not update the notification outbox for booking {}: {}",
                        notification.getBookingId(), ex.getClass().getSimpleName());
            }
        }
    }

    private void publish(Long bookingId) {
        var pending = notifications.findForPublish(bookingId)
                .filter(notification -> notification.isDue(Instant.now()));
        if (pending.isEmpty()) return;
        BookingNotification notification = pending.get();
        try {
            kafkaTemplate.send(TOPIC, bookingId.toString(), message(notification)).get(12, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Notification publisher was interrupted.", ex);
        } catch (Exception ex) {
            notification.retryLater(Instant.now());
            log.warn("Will retry confirmation for booking {} after a Kafka publish failure: {}",
                    bookingId, ex.getClass().getSimpleName());
            return;
        }
        notifications.delete(notification);
    }

    private BookingNotificationEvent message(BookingNotification notification) {
        Long eventId = notification.getEventId();
        Long seatId = notification.getSeatId();
        BookingNotificationEvent event = BookingNotificationEvent.builder()
                .bookingId(notification.getBookingId())
                .userId(notification.getUserId())
                .userEmail(notification.getRecipientEmail())
                .userName("SeatSync customer")
                .eventId(eventId)
                .eventTitle(lookup("events", eventId, "title", "Event #" + eventId))
                .seatId(seatId)
                .seatNumber(seatLabels(notification))
                .price(notification.getAmount())
                .status("CONFIRMED")
                .build();
        event.setAmountMinor(notification.getAmountMinor());
        event.setCurrency(notification.getCurrency());
        return event;
    }

    private String seatLabels(BookingNotification notification) {
        var seatIds = notification.getSeatIds();
        if (seatIds.size() == 1) {
            Long id = seatIds.get(0);
            return lookup("seats", id, "seatNumber", "reference #" + id);
        }
        Map<Long, String> labels = new HashMap<>();
        try {
            Map<?, ?>[] seats = restTemplate.getForObject("https://api-gateway:8080/api/seats/event/{id}",
                    Map[].class, notification.getEventId());
            if (seats != null) {
                for (Map<?, ?> seat : seats) {
                    if (seat.get("id") instanceof Number id && seat.get("seatNumber") instanceof String label) {
                        labels.put(id.longValue(), label);
                    }
                }
            }
        } catch (RestClientException ex) {
            log.debug("Could not load seat labels for booking {}", notification.getBookingId());
        }
        return seatIds.stream().map(id -> labels.getOrDefault(id, "reference #" + id))
                .collect(Collectors.joining(", "));
    }

    private String lookup(String resource, Long id, String field, String fallback) {
        try {
            Map<?, ?> result = restTemplate.getForObject("https://api-gateway:8080/api/{resource}/{id}",
                    Map.class, resource, id);
            if (result != null && result.get(field) instanceof String value && !value.isBlank()) return value;
        } catch (RestClientException ex) {
            log.debug("Could not load {} metadata for reference {}", resource, id);
        }
        return fallback;
    }
}
