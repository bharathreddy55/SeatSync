package com.seatsync.userservice.repository;

import com.seatsync.userservice.model.PasswordResetDelivery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PasswordResetDeliveryRepository extends JpaRepository<PasswordResetDelivery, Long> {
    List<PasswordResetDelivery> findTop10ByPublishAfterLessThanEqualOrderByPublishAfterAscIdAsc(Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select delivery from PasswordResetDelivery delivery where delivery.id = :id")
    Optional<PasswordResetDelivery> lockById(@Param("id") Long id);
}
