package com.seatsync.bookingservice.repository;

import com.seatsync.bookingservice.model.BookingNotification;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BookingNotificationRepository extends JpaRepository<BookingNotification, Long> {
    List<BookingNotification> findTop10ByPublishAfterLessThanEqualOrderByPublishAfterAscBookingIdAsc(Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select notification from BookingNotification notification where notification.bookingId = :bookingId")
    Optional<BookingNotification> findForPublish(@Param("bookingId") Long bookingId);
}
