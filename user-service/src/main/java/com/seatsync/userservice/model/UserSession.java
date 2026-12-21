package com.seatsync.userservice.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_sessions", indexes = {
        @Index(name = "user_sessions_owner_idx", columnList = "user_id"),
        @Index(name = "user_sessions_expiry_idx", columnList = "expires_at")
})
public class UserSession {
    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(length = 64, unique = true, nullable = false)
    private String refreshDigest;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected UserSession() {}

    public UserSession(UUID id, Long userId, String refreshDigest, Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.refreshDigest = refreshDigest;
        this.expiresAt = expiresAt;
    }

    public UUID getId() { return id; }
    public Long getUserId() { return userId; }
    public Instant getExpiresAt() { return expiresAt; }
    public void rotate(String digest) { refreshDigest = digest; }
}
