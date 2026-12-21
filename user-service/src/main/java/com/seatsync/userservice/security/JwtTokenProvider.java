package com.seatsync.userservice.security;

import com.seatsync.userservice.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    private final javax.crypto.SecretKey signingKey;
    private final JwtParser accessTokens;
    private final long accessLifetimeMs;

    public JwtTokenProvider(@Value("${jwt.secret}") String key, @Value("${jwt.expiration}") long accessLifetimeMs) {
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(key));
        this.accessLifetimeMs = accessLifetimeMs;
        this.accessTokens = Jwts.parser().verifyWith(signingKey).requireIssuer("seatsync-user-service")
                .requireAudience("seatsync-api").require("token_use", "access").build();
    }

    public String generateAccessToken(User user, UUID sessionId, Instant sessionExpiry) {
        Instant now = Instant.now();
        Instant expiry = now.plusMillis(accessLifetimeMs);
        if (sessionExpiry.isBefore(expiry)) expiry = sessionExpiry;
        return Jwts.builder()
                .issuer("seatsync-user-service")
                .audience().add("seatsync-api").and()
                .claim("token_use", "access")
                .claim("sid", sessionId.toString())
                .claim("userId", user.getId())
                .claim("role", user.getRole().name())
                .id(UUID.randomUUID().toString())
                .subject(user.getEmail())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(signingKey)
                .compact();
    }

    public Claims parseAccessToken(String token) {
        return accessTokens.parseSignedClaims(token).getPayload();
    }
}
