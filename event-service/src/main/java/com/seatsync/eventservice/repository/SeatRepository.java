package com.seatsync.eventservice.repository;

import jakarta.persistence.LockModeType;
import com.seatsync.eventservice.model.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Optional;

public interface SeatRepository extends JpaRepository<Seat, Long> {
    List<Seat> findByEventId(Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Seat> findByIdAndEventId(Long id, Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Seat> findByEventIdAndIdInOrderByIdAsc(Long eventId, List<Long> ids);
}
