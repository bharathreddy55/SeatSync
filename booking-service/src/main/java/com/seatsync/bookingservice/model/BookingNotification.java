package com.seatsync.bookingservice.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.List;
import java.util.Arrays;
import java.util.stream.Collectors;

@Entity
@Table(name = "booking_notification_outbox", indexes = @Index(
        name = "booking_notification_outbox_due_idx", columnList = "publish_after, booking_id"))
public class BookingNotification {
    @Id
    @Column(name = "booking_id")
    private Long bookingId;
    private Long userId;
    private String recipientEmail;
    private Long eventId;
    private Long seatId;
    private String seatIds;
    private Double amount;
    private Long amountMinor;
    private String currency;
    @Column(name = "publish_after")
    private Instant publishAfter;
    private int failures;

    protected BookingNotification() {}

    public BookingNotification(Booking booking, String recipientEmail, Double amount) {
        this(List.of(booking), recipientEmail, amount, booking.getPriceMinor());
    }

    public BookingNotification(List<Booking> seats, String recipientEmail, Double amount, Long amountMinor) {
        Booking booking = seats.get(0);
        this.bookingId = booking.getId();
        this.userId = booking.getUserId();
        this.recipientEmail = recipientEmail;
        this.eventId = booking.getEventId();
        this.seatId = booking.getSeatId();
        this.seatIds = seats.stream().map(seat -> seat.getSeatId().toString()).collect(Collectors.joining(","));
        this.amount = amount;
        this.amountMinor = amountMinor;
        this.currency = booking.getCurrency();
    }

    public Long getBookingId() { return bookingId; }
    public Long getUserId() { return userId; }
    public String getRecipientEmail() { return recipientEmail; }
    public Long getEventId() { return eventId; }
    public Long getSeatId() { return seatId; }
    public List<Long> getSeatIds() {
        return seatIds == null ? List.of(seatId) : Arrays.stream(seatIds.split(",")).map(Long::valueOf).toList();
    }
    public Double getAmount() { return amount; }
    public Long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }

    public void makeReady(Instant now) {
        publishAfter = now;
    }

    public boolean isDue(Instant now) {
        return publishAfter != null && !publishAfter.isAfter(now);
    }

    public void retryLater(Instant now) {
        long seconds = Math.min(300, 5L << Math.min(failures, 6));
        failures = Math.min(failures + 1, 7);
        publishAfter = now.plusSeconds(seconds);
    }
}
