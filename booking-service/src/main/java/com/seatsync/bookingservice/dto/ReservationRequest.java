package com.seatsync.bookingservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ReservationRequest(@NotNull @Positive Long eventId,
                                 @NotNull @Size(min = 1, max = 10) List<@NotNull @Positive Long> seatIds) {}
