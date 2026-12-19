package com.seatsync.bookingservice.repository;

import com.seatsync.bookingservice.model.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByUserId(Long userId);
    List<Booking> findByEventId(Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select booking from Booking booking where booking.id = :id")
    Optional<Booking> findForUpdate(@Param("id") Long id);

    @Query("select coalesce(booking.reservationId, booking.id) from Booking booking where booking.id = :id")
    Optional<Long> findReservationLeaderId(@Param("id") Long id);

    List<Booking> findByReservationIdOrderByIdAsc(Long reservationId);

    default List<Booking> findReservationForUpdate(Long id) {
        return findReservationLeaderId(id).flatMap(this::findForUpdate).map(this::reservationMembers).orElseGet(List::of);
    }

    default List<Booking> reservationMembers(Booking leader) {
        return leader.getReservationId() == null ? List.of(leader) : findByReservationIdOrderByIdAsc(leader.getId());
    }
}
