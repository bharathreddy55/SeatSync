package com.seatsync.userservice.repository;

import com.seatsync.userservice.model.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {
    @Query("select s.userId from UserSession s where s.refreshDigest = :digest")
    Optional<Long> findOwner(@Param("digest") String digest);
    Optional<UserSession> findByRefreshDigest(String digest);
    List<UserSession> findByUserId(Long userId);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.expiresAt <= :now")
    void removeExpired(@Param("now") Instant now);
}
