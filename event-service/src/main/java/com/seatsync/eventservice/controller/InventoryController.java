package com.seatsync.eventservice.controller;

import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.security.EventAccess;
import com.seatsync.eventservice.service.SeatService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/seats")
public class InventoryController {
    private final SeatService seats;
    private final EventAccess access;

    public InventoryController(SeatService seats, EventAccess access) {
        this.seats = seats;
        this.access = access;
    }

    @PutMapping("/{id}/status/{status}")
    public ResponseEntity<SeatService.SeatHold> updateSeatStatus(@PathVariable("id") Long id,
            @PathVariable("status") SeatStatus status,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var command = access.requireInventoryCommand(authorization, id, status);
        var hold = seats.updateSeatStatus(id, command.eventId(), command.holdId(), status);
        return hold == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(hold);
    }

    @PutMapping("/reservation/status/{status}")
    public ResponseEntity<SeatService.ReservationHold> updateReservation(@PathVariable("status") SeatStatus status,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var command = access.requireReservationCommand(authorization, status);
        var hold = seats.updateReservation(command.seatIds(), command.eventId(), command.holdId(), status);
        return hold == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(hold);
    }
}
