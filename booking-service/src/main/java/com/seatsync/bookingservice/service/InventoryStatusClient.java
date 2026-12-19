package com.seatsync.bookingservice.service;

import com.seatsync.bookingservice.model.Booking;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class InventoryStatusClient {
    public enum Status { HELD, BOOKED, AVAILABLE }

    private final RestTemplate restTemplate;
    private final SecretKey signingKey;

    public InventoryStatusClient(RestTemplate restTemplate,
                                 @Value("${INVENTORY_SIGNING_KEY}") String signingKey) {
        this.restTemplate = restTemplate;
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(signingKey));
    }

    public HoldResponse hold(Long seatId, Long eventId, UUID holdId) {
        HoldResponse hold = send(seatId, null, eventId, holdId, Status.HELD, HoldResponse.class);
        if (hold == null || hold.expiresAt() == null || hold.priceMinor() == null || hold.priceMinor() <= 0
                || hold.priceMinor() > Integer.MAX_VALUE || !"USD".equals(hold.currency())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Inventory did not return a valid USD hold quote.");
        }
        return hold;
    }

    public void update(Long seatId, Long eventId, UUID holdId, Status status) {
        send(seatId, null, eventId, holdId, status, Void.class);
    }

    public ReservationHold holdReservation(List<Long> seatIds, Long eventId, UUID holdId) {
        var hold = send(null, seatIds, eventId, holdId, Status.HELD, ReservationHold.class);
        if (hold == null || hold.expiresAt() == null || !"USD".equals(hold.currency()) || hold.seats() == null
                || hold.seats().stream().anyMatch(quote -> quote == null || quote.seatId() == null
                    || quote.priceMinor() == null || quote.priceMinor() <= 0 || quote.priceMinor() > Integer.MAX_VALUE)
                || !seatIds.equals(hold.seats().stream().map(SeatQuote::seatId).toList())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Inventory did not quote every seat in this reservation.");
        }
        return hold;
    }

    public void updateReservation(List<Long> seatIds, Long eventId, UUID holdId, Status status) {
        send(null, seatIds, eventId, holdId, status, Void.class);
    }

    public void updateBookings(List<Booking> bookings, Status status) {
        Booking first = bookings.get(0);
        if (first.getReservationId() == null) {
            update(first.getSeatId(), first.getEventId(), first.getHoldId(), status);
        } else {
            updateReservation(bookings.stream().map(Booking::getSeatId).sorted().toList(),
                    first.getEventId(), first.getHoldId(), status);
        }
    }

    private <T> T send(Long seatId, List<Long> seatIds, Long eventId, UUID holdId, Status status, Class<T> responseType) {
        Instant now = Instant.now();
        var command = Jwts.builder()
                .issuer("seatsync-booking-service")
                .audience().add("seatsync-event-service").and()
                .subject(seatIds == null ? seatId.toString() : "seat-reservation")
                .id(UUID.randomUUID().toString())
                .claim("token_use", "inventory")
                .claim("status", status.name())
                .claim("event_id", eventId)
                .claim("hold_id", holdId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(20)));
        if (seatIds != null) {
            command.claim("seat_ids", seatIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(command.signWith(signingKey).compact());
        var entity = new HttpEntity<Void>(headers);
        try {
            if (seatIds != null) {
                return restTemplate.exchange("https://event-service/internal/seats/reservation/status/{status}",
                        HttpMethod.PUT, entity, responseType, status.name()).getBody();
            }
            return restTemplate.exchange("https://event-service/internal/seats/{id}/status/{status}",
                    HttpMethod.PUT, entity, responseType, seatId, status.name()).getBody();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 409) {
                throw new SeatUnavailableException(HttpStatus.CONFLICT, "The seat is unavailable or its hold has expired.");
            }
            if (ex.getStatusCode().value() == 404) {
                throw new SeatUnavailableException(HttpStatus.NOT_FOUND, "Seat not found for this event.");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Inventory could not process the seat update.");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Inventory is temporarily unavailable.");
        }
    }

    public record HoldResponse(Instant expiresAt, Long priceMinor, String currency) {}
    public record SeatQuote(Long seatId, Long priceMinor) {}
    public record ReservationHold(Instant expiresAt, String currency, List<SeatQuote> seats) {}

    public static class SeatUnavailableException extends ResponseStatusException {
        public SeatUnavailableException(HttpStatus status, String reason) {
            super(status, reason);
        }
    }
}
