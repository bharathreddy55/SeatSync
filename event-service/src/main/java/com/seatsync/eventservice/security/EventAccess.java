package com.seatsync.eventservice.security;

import com.seatsync.eventservice.model.SeatStatus;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
public class EventAccess {
    private final JwtParser organizerTokens;
    private final JwtParser inventoryTokens;
    private final StringRedisTemplate redis;

    public EventAccess(@Value("${JWT_SECRET}") String userKey,
                       @Value("${INVENTORY_SIGNING_KEY}") String inventoryKey,
                       StringRedisTemplate redis) {
        SecretKey userSigningKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(userKey));
        SecretKey inventorySigningKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(inventoryKey));
        if (MessageDigest.isEqual(userSigningKey.getEncoded(), inventorySigningKey.getEncoded())) {
            throw new IllegalArgumentException("User and inventory signing keys must be different.");
        }
        this.organizerTokens = Jwts.parser().verifyWith(userSigningKey)
                .requireIssuer("seatsync-user-service")
                .requireAudience("seatsync-api")
                .require("token_use", "access")
                .build();
        this.inventoryTokens = Jwts.parser().verifyWith(inventorySigningKey)
                .requireIssuer("seatsync-booking-service")
                .requireAudience("seatsync-event-service")
                .require("token_use", "inventory")
                .build();
        this.redis = redis;
    }

    public void requireOrganizer(String authorization) {
        String token = bearerToken(authorization);
        Claims claims = parse(organizerTokens, token);
        Long userId;
        UUID sessionId;
        try {
            userId = claims.get("userId", Long.class);
            String sid = claims.get("sid", String.class);
            if (userId == null || userId <= 0 || sid == null) throw unauthorized();
            sessionId = UUID.fromString(sid);
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
        if (!Boolean.TRUE.equals(redis.hasKey("auth:session:{" + userId + "}:" + sessionId))) {
            throw unauthorized();
        }
        if (!"ADMIN".equals(claims.get("role"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organizer access is required.");
        }
    }

    public InventoryCommand requireInventoryCommand(String authorization, Long seatId, SeatStatus status) {
        Claims claims = parse(inventoryTokens, bearerToken(authorization));
        return authorizeCommand(claims, seatId.toString(), status);
    }

    public ReservationCommand requireReservationCommand(String authorization, SeatStatus status) {
        Claims claims = parse(inventoryTokens, bearerToken(authorization));
        InventoryCommand command = authorizeCommand(claims, "seat-reservation", status);
        try {
            String encodedSeats = claims.get("seat_ids", String.class);
            if (encodedSeats == null || !encodedSeats.matches("[1-9][0-9]*(,[1-9][0-9]*){0,9}")) {
                throw unauthorized();
            }
            List<Long> seatIds = Arrays.stream(encodedSeats.split(",")).map(Long::valueOf).distinct().sorted().toList();
            if (seatIds.size() != encodedSeats.split(",").length) throw unauthorized();
            return new ReservationCommand(command.eventId(), command.holdId(), seatIds);
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
    }

    private InventoryCommand authorizeCommand(Claims claims, String subject, SeatStatus status) {
        if (!subject.equals(claims.getSubject()) || !status.name().equals(claims.get("status"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This credential does not authorize the seat update.");
        }
        String commandId = claims.getId();
        Duration remaining = Duration.between(Instant.now(), claims.getExpiration().toInstant());
        if (commandId == null || commandId.isBlank() || remaining.toMillis() <= 0
                || remaining.compareTo(Duration.ofSeconds(30)) > 0) {
            throw unauthorized();
        }
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("seat:command:" + commandId, "used", remaining))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "This seat command was already used.");
        }
        try {
            Long eventId = claims.get("event_id", Long.class);
            String holdId = claims.get("hold_id", String.class);
            if (eventId == null || eventId <= 0 || holdId == null) throw unauthorized();
            return new InventoryCommand(eventId, UUID.fromString(holdId));
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
    }

    public record InventoryCommand(Long eventId, UUID holdId) {}
    public record ReservationCommand(Long eventId, UUID holdId, List<Long> seatIds) {}

    private static String bearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw unauthorized();
        }
        return authorization.substring(7);
    }

    private static Claims parse(JwtParser parser, String token) {
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            if (claims.getExpiration() == null) throw unauthorized();
            return claims;
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid authorization is required.");
    }
}
