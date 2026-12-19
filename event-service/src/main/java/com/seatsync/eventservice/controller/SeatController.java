package com.seatsync.eventservice.controller;

import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.service.SeatService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.time.Instant;

@RestController
@RequestMapping("/api/seats")
public class SeatController {

    private final SeatService seatService;

    public SeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    @GetMapping("/event/{eventId}")
    public ResponseEntity<List<SeatView>> getSeatsByEventId(@PathVariable("eventId") Long eventId) {
        Instant now = Instant.now();
        return ResponseEntity.ok(seatService.getSeatsByEventId(eventId).stream()
                .map(seat -> SeatView.from(seat, now)).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<SeatView> getSeatById(@PathVariable("id") Long id) {
        return ResponseEntity.ok(SeatView.from(seatService.getSeatById(id), Instant.now()));
    }

    public record SeatView(Long id, Long eventId, String seatNumber, Double price, SeatStatus status, Long version) {
        static SeatView from(Seat seat, Instant now) {
            return new SeatView(seat.getId(), seat.getEventId(), seat.getSeatNumber(), seat.getPrice(),
                    SeatService.currentStatus(seat, now), seat.getVersion());
        }
    }
}
