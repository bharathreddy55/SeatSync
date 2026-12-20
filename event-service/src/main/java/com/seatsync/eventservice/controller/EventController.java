package com.seatsync.eventservice.controller;

import com.seatsync.eventservice.dto.EventRequest;
import com.seatsync.eventservice.model.Event;
import com.seatsync.eventservice.security.EventAccess;
import com.seatsync.eventservice.service.EventService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService eventService;
    private final EventAccess access;

    public EventController(EventService eventService, EventAccess access) {
        this.eventService = eventService;
        this.access = access;
    }

    @PostMapping
    public ResponseEntity<Event> createEvent(@RequestBody EventRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        access.requireOrganizer(authorization);
        return ResponseEntity.ok(eventService.createEvent(request));
    }

    @GetMapping
    public ResponseEntity<List<Event>> getAllEvents() {
        return ResponseEntity.ok(eventService.getAllEvents());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Event> getEventById(@PathVariable("id") Long id) {
        return ResponseEntity.ok(eventService.getEventById(id));
    }

    @GetMapping("/search")
    public ResponseEntity<List<Event>> searchEvents(@RequestParam("query") String query) {
        return ResponseEntity.ok(eventService.searchEvents(query));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> retireEvent(@PathVariable("id") Long id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        access.requireOrganizer(authorization);
        eventService.retireEvent(id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> showEventError(ResponseStatusException exception) {
        String message = exception.getReason() == null ? "The event request could not be completed." : exception.getReason();
        return ResponseEntity.status(exception.getStatusCode()).body(Map.of("error", message));
    }
}
