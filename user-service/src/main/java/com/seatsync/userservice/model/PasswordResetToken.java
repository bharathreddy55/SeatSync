package com.seatsync.userservice.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "password_reset_tokens", indexes = {
        @Index(name = "password_reset_user_idx", columnList = "user_id"),
        @Index(name = "password_reset_expiry_idx", columnList = "expires_at")
})
public class PasswordResetToken {
    @Id
    @Column(length = 64)
    private String digest;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected PasswordResetToken() {}

    public PasswordResetToken(String digest, Long userId, Instant expiresAt) {
        this.digest = digest;
        this.userId = userId;
        this.expiresAt = expiresAt;
    }

    public boolean isActiveAt(Instant now) {
        return expiresAt.isAfter(now);
    }
}
