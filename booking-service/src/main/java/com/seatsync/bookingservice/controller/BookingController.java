package com.seatsync.bookingservice.controller;

import com.seatsync.bookingservice.dto.BookingRequest;
import com.seatsync.bookingservice.dto.BookingResponse;
import com.seatsync.bookingservice.dto.ReservationRequest;
import com.seatsync.bookingservice.security.BookingAccess;
import com.seatsync.bookingservice.service.BookingService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookingService;
    private final BookingAccess access;

    public BookingController(BookingService bookingService, BookingAccess access) {
        this.bookingService = bookingService;
        this.access = access;
    }

    @PostMapping({"", "/book"})
    public ResponseEntity<BookingResponse> createBooking(@Valid @RequestBody BookingRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        request.setUserId(access.authenticate(authorization).userId());
        return ResponseEntity.ok(bookingService.createBooking(request));
    }

    @PostMapping("/reservations")
    public ResponseEntity<BookingService.ReservationResponse> createReservation(@Valid @RequestBody ReservationRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok(bookingService.createReservation(request, access.authenticate(authorization).userId()));
    }

    @GetMapping("/reservations/{id}")
    public ResponseEntity<BookingService.ReservationResponse> getReservation(@PathVariable("id") Long id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok(bookingService.getReservation(id, access.authenticate(authorization).userId()));
    }

    @GetMapping
    public ResponseEntity<List<BookingResponse>> getAllBookings(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        access.authenticate(authorization).requireOrganizer();
        return ResponseEntity.ok(bookingService.getAllBookings());
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<List<BookingResponse>> getBookingsByUserId(@PathVariable("userId") Long userId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var caller = access.authenticate(authorization);
        caller.requireOwner(userId);
        return ResponseEntity.ok(bookingService.getBookingsByUserId(caller.userId()));
    }

    @GetMapping("/me")
    public ResponseEntity<List<BookingResponse>> getMyBookings(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok(bookingService.getBookingsByUserId(access.authenticate(authorization).userId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BookingResponse> getBookingById(@PathVariable("id") Long id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var caller = access.authenticate(authorization);
        BookingResponse booking = bookingService.getBookingById(id);
        caller.requireOwner(booking.getUserId());
        return ResponseEntity.ok(booking);
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<BookingResponse> cancelBooking(@PathVariable("id") Long id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var caller = access.authenticate(authorization);
        return ResponseEntity.ok(bookingService.cancelBooking(id, caller.userId()));
    }
}
