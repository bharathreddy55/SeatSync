package com.seatsync.eventservice.service;

import com.seatsync.eventservice.model.Event;
import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.model.UsdSeatPrice;
import com.seatsync.eventservice.repository.SeatRepository;
import com.seatsync.eventservice.repository.EventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

@Service
public class SeatService {
    private static final Duration HOLD_DURATION = Duration.ofMinutes(5);

    private final SeatRepository seatRepository;
    private final EventRepository events;

    public SeatService(SeatRepository seatRepository, EventRepository events) {
        this.seatRepository = seatRepository;
        this.events = events;
    }

    public List<Seat> getSeatsByEventId(Long eventId) {
        return seatRepository.findByEventId(eventId);
    }

    public Seat getSeatById(Long seatId) {
        return seatRepository.findById(seatId)
                .orElseThrow(() -> new IllegalArgumentException("Seat not found with ID: " + seatId));
    }

    @Transactional
    public SeatHold updateSeatStatus(Long seatId, Long eventId, UUID holdId, SeatStatus status) {
        if (status == SeatStatus.HELD) requireActiveEvent(eventId);
        Seat seat = seatRepository.findByIdAndEventId(seatId, eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Seat not found for this event."));
        return applyStatus(seat, holdId, status, Instant.now(), 1);
    }

    @Transactional
    public ReservationHold updateReservation(List<Long> seatIds, Long eventId, UUID holdId, SeatStatus status) {
        if (status == SeatStatus.HELD) requireActiveEvent(eventId);
        List<Seat> seats = seatRepository.findByEventIdAndIdInOrderByIdAsc(eventId, seatIds);
        if (seats.size() != seatIds.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "One or more seats do not belong to this event.");
        }
        if (status == SeatStatus.HELD && seats.stream().anyMatch(seat -> holdId.equals(seat.getHoldId()))
                && seats.stream().anyMatch(seat -> !holdId.equals(seat.getHoldId()))) {
            throw conflict();
        }
        Instant now = Instant.now();
        List<SeatQuote> quotes = new ArrayList<>(seats.size());
        Instant expiresAt = null;
        for (Seat seat : seats) {
            SeatHold hold = applyStatus(seat, holdId, status, now, seats.size());
            if (hold != null) {
                expiresAt = hold.expiresAt();
                quotes.add(new SeatQuote(seat.getId(), hold.priceMinor()));
            }
        }
        return status == SeatStatus.HELD ? new ReservationHold(expiresAt, UsdSeatPrice.CURRENCY, quotes) : null;
    }

    private void requireActiveEvent(Long eventId) {
        String currentStatus = events.lockStatusForReservation(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if (!Event.ACTIVE.equals(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This event is closed to new reservations.");
        }
    }

    private SeatHold applyStatus(Seat seat, UUID holdId, SeatStatus status, Instant now, int holdSize) {
        boolean sameHold = holdId.equals(seat.getHoldId());
        boolean held = seat.getStatus() == SeatStatus.HELD;
        if (sameHold && seat.getHoldSize() != holdSize) throw conflict();

        switch (status) {
            case HELD -> {
                if (held && sameHold && !isExpired(seat, now)) {
                    if (seat.getHoldPriceMinor() == null) throw conflict();
                    return holdQuote(seat);
                }
                if (currentStatus(seat, now) != SeatStatus.AVAILABLE || sameHold) throw conflict();
                seat.setHoldPriceMinor(priceForNewHold(seat));
                seat.setStatus(SeatStatus.HELD);
                seat.setHoldId(holdId);
                seat.setHoldSize(holdSize);
                seat.setHoldExpiresAt(now.plus(HOLD_DURATION));
                return holdQuote(seat);
            }
            case BOOKED -> {
                if (sameHold && seat.getStatus() == SeatStatus.BOOKED) return null;
                if (!sameHold || !held || seat.getHoldExpiresAt() == null || isExpired(seat, now)) throw conflict();
                seat.setStatus(SeatStatus.BOOKED);
            }
            case AVAILABLE -> {
                if (sameHold && seat.getStatus() == SeatStatus.AVAILABLE) return null;
                if (!sameHold || !held) throw conflict();
                seat.setStatus(SeatStatus.AVAILABLE);
                seat.setHoldExpiresAt(null);
                seat.setHoldPriceMinor(null);
            }
            case CANCELLED -> throw conflict();
        }
        return null;
    }

    private static long priceForNewHold(Seat seat) {
        Long priceMinor = seat.getPriceMinor();
        if (priceMinor != null && priceMinor > 0 && priceMinor <= Integer.MAX_VALUE) return priceMinor;
        Double legacyPrice = seat.getPrice();
        if (priceMinor == null && legacyPrice != null && Double.isFinite(legacyPrice)) {
            try {
                return UsdSeatPrice.toMinorUnits(BigDecimal.valueOf(legacyPrice));
            } catch (ArithmeticException ignored) {
                // Invalid historical prices require an explicit correction.
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "This seat does not have a valid USD price.");
    }

    private static SeatHold holdQuote(Seat seat) {
        return new SeatHold(seat.getHoldExpiresAt(), seat.getHoldPriceMinor(), UsdSeatPrice.CURRENCY);
    }

    public record SeatHold(Instant expiresAt, long priceMinor, String currency) {}
    public record SeatQuote(Long seatId, long priceMinor) {}
    public record ReservationHold(Instant expiresAt, String currency, List<SeatQuote> seats) {}

    public static SeatStatus currentStatus(Seat seat, Instant now) {
        return seat.getStatus() == SeatStatus.HELD && isExpired(seat, now)
                ? SeatStatus.AVAILABLE : seat.getStatus();
    }

    private static boolean isExpired(Seat seat, Instant now) {
        return seat.getHoldExpiresAt() != null && !seat.getHoldExpiresAt().isAfter(now);
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "The seat is unavailable or its hold has expired.");
    }
}
