package com.seatsync.eventservice.controller;

import com.seatsync.eventservice.dto.VenueRequest;
import com.seatsync.eventservice.model.Venue;
import com.seatsync.eventservice.security.EventAccess;
import com.seatsync.eventservice.service.VenueService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/venues")
public class VenueController {

    private final VenueService venueService;
    private final EventAccess access;

    public VenueController(VenueService venueService, EventAccess access) {
        this.venueService = venueService;
        this.access = access;
    }

    @PostMapping
    public ResponseEntity<Venue> createVenue(@Valid @RequestBody VenueRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        access.requireOrganizer(authorization);
        return ResponseEntity.ok(venueService.createVenue(request));
    }

    @GetMapping
    public ResponseEntity<List<Venue>> getAllVenues() {
        return ResponseEntity.ok(venueService.getAllVenues());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Venue> getVenueById(@PathVariable("id") Long id) {
        return ResponseEntity.ok(venueService.getVenueById(id));
    }
}
