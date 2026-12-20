package com.seatsync.eventservice.repository;

import jakarta.persistence.LockModeType;
import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SeatRepository extends JpaRepository<Seat, Long> {
    List<Seat> findByEventId(Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Seat> findByIdAndEventId(Long id, Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Seat> findByEventIdAndIdInOrderByIdAsc(Long eventId, List<Long> ids);

    @Query("""
            select count(seat) from Seat seat
            where seat.eventId = :eventId and seat.status = :held
              and (seat.holdExpiresAt is null or seat.holdExpiresAt > :now)
            """)
    long countActiveHolds(@Param("eventId") Long eventId, @Param("held") SeatStatus held, @Param("now") Instant now);
}
