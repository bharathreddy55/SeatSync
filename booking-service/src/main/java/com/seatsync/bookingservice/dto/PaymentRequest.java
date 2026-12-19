package com.seatsync.bookingservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Request to simulate payment for a booking. */
@JsonIgnoreProperties("amount")
public class PaymentRequest {
    @NotNull(message = "Booking ID is required")
    @Positive(message = "Booking ID must be greater than zero")
    private Long bookingId;

    public PaymentRequest() {}

    public Long getBookingId() { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }
}
