package com.seatsync.userservice.security;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collection;
import java.util.UUID;

@Service
public class SessionAccess {
    private final StringRedisTemplate redis;

    public SessionAccess(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void activate(Long userId, UUID id, Duration lifetime) {
        redis.opsForValue().set(key(userId, id), "active", lifetime);
    }

    public boolean isActive(Long userId, UUID id) {
        return Boolean.TRUE.equals(redis.hasKey(key(userId, id)));
    }

    public void revoke(Long userId, Collection<UUID> ids) {
        if (!ids.isEmpty()) redis.delete(ids.stream().map(id -> key(userId, id)).toList());
    }

    private String key(Long userId, UUID id) {
        return "auth:session:{" + userId + "}:" + id;
    }
}
