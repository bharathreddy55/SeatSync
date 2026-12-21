package com.seatsync.userservice.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "password_reset_outbox", indexes = @Index(
        name = "password_reset_outbox_due_idx", columnList = "publish_after, id"))
public class PasswordResetDelivery {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private Instant requestedAt;

    @Column(name = "publish_after", nullable = false)
    private Instant publishAfter;
    private UUID leaseId;
    private int failures;

    protected PasswordResetDelivery() {}

    public PasswordResetDelivery(String email, Instant now) {
        this.email = email;
        this.requestedAt = now;
        this.publishAfter = now;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public Instant getRequestedAt() { return requestedAt; }

    public boolean isDue(Instant now) {
        return !publishAfter.isAfter(now);
    }

    public UUID claim(Instant now, Duration lease) {
        leaseId = UUID.randomUUID();
        publishAfter = now.plus(lease);
        return leaseId;
    }

    public boolean ownsLease(UUID claimId) {
        return claimId.equals(leaseId);
    }

    public void retryLater(Instant now) {
        long delaySeconds = Math.min(300, 5L << Math.min(failures, 6));
        failures = Math.min(failures + 1, 7);
        publishAfter = now.plusSeconds(delaySeconds);
        leaseId = null;
    }
}
