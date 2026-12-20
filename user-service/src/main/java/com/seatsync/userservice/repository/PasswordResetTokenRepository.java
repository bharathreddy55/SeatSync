package com.seatsync.userservice.repository;

import com.seatsync.userservice.model.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {
    @Query("select token.userId from PasswordResetToken token where token.digest = :digest")
    Optional<Long> findOwner(@Param("digest") String digest);

    @Modifying
    @Query("delete from PasswordResetToken token where token.userId = :userId")
    void revokeForUser(@Param("userId") Long userId);

    @Transactional
    @Modifying
    @Query("delete from PasswordResetToken token where token.expiresAt <= :now")
    void removeExpired(@Param("now") Instant now);
}
