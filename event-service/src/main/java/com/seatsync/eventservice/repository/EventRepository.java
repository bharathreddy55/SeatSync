package com.seatsync.eventservice.repository;

import com.seatsync.eventservice.model.Event;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long> {
    List<Event> findByStatus(String status);
    List<Event> findByStatusAndTitleContainingIgnoreCase(String status, String title);

    @Query(value = "select status from events where id = :id for share", nativeQuery = true)
    Optional<String> lockStatusForReservation(@Param("id") Long id);

    @Query(value = "select * from events where id = :id for update", nativeQuery = true)
    Optional<Event> lockForRetirement(@Param("id") Long id);
}
