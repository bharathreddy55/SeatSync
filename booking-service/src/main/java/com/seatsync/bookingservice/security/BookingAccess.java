package com.seatsync.bookingservice.security;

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

import java.util.Objects;
import java.util.UUID;

@Component
public class BookingAccess {
    private final JwtParser parser;
    private final StringRedisTemplate redis;

    public BookingAccess(@Value("${JWT_SECRET}") String signingKey, StringRedisTemplate redis) {
        this.parser = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(signingKey)))
                .requireIssuer("seatsync-user-service")
                .requireAudience("seatsync-api")
                .require("token_use", "access")
                .build();
        this.redis = redis;
    }

    public Caller authenticate(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw unauthorized();
        }
        String token = authorization.substring(7);
        Claims claims;
        Long userId;
        String role;
        UUID sessionId;
        try {
            claims = parser.parseSignedClaims(token).getPayload();
            userId = claims.get("userId", Long.class);
            role = claims.get("role", String.class);
            String sid = claims.get("sid", String.class);
            if (sid == null) throw unauthorized();
            sessionId = UUID.fromString(sid);
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
        String email = claims.getSubject();
        if (claims.getExpiration() == null || userId == null || userId <= 0 || email == null || email.isBlank()
                || !("USER".equals(role) || "ADMIN".equals(role))) {
            throw unauthorized();
        }
        if (!Boolean.TRUE.equals(redis.hasKey("auth:session:{" + userId + "}:" + sessionId))) {
            throw unauthorized();
        }
        return new Caller(userId, "ADMIN".equals(role), email);
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to continue.");
    }

    public record Caller(Long userId, boolean organizer, String email) {
        public void requireOwner(Long ownerId) {
            if (!Objects.equals(userId, ownerId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found.");
            }
        }

        public void requireOrganizer() {
            if (!organizer) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organizer access is required.");
            }
        }
    }
}
