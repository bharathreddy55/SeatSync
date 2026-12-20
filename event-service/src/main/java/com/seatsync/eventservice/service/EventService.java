package com.seatsync.eventservice.service;

import com.seatsync.eventservice.dto.EventRequest;
import com.seatsync.eventservice.exception.RequestFieldException;
import com.seatsync.eventservice.model.Event;
import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.model.UsdSeatPrice;
import com.seatsync.eventservice.model.Venue;
import com.seatsync.eventservice.repository.EventRepository;
import com.seatsync.eventservice.repository.SeatRepository;
import com.seatsync.eventservice.repository.VenueRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final VenueRepository venueRepository;
    private final SeatRepository seatRepository;

    public EventService(EventRepository eventRepository, VenueRepository venueRepository, SeatRepository seatRepository) {
        this.eventRepository = eventRepository;
        this.venueRepository = venueRepository;
        this.seatRepository = seatRepository;
    }

    @Transactional
    public Event createEvent(EventRequest request) {
        if (request.getDate().getYear() > 9999) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "date", "Enter a year from 1 to 9999.");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (request.getDate().isBefore(now.toLocalDate())) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "date", "Choose an event date that has not passed in UTC.");
        }
        if (!LocalDateTime.of(request.getDate(), request.getTime()).isAfter(now)) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "time", "Choose a UTC start time in the future.");
        }
        long seatPrice;
        try {
            seatPrice = UsdSeatPrice.toMinorUnits(request.getPrice() != null ? request.getPrice() : BigDecimal.valueOf(100));
        } catch (ArithmeticException ex) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "price",
                    "Seat price must be a positive USD amount with no fractions of a cent, up to $21,474,836.47.");
        }
        Venue venue = venueRepository.findById(request.getVenueId())
                .orElseThrow(() -> new RequestFieldException(HttpStatus.NOT_FOUND, "venueId", "Choose an existing venue."));

        long totalSeatsToCreate = (long) request.getRows() * request.getCols();
        if (totalSeatsToCreate > EventRequest.MAX_SEATS) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "cols",
                    "Reduce the rows or columns so the layout has no more than 10,000 seats.");
        }
        if (totalSeatsToCreate > venue.getCapacity()) {
            throw new RequestFieldException(HttpStatus.BAD_REQUEST, "cols",
                    "The " + totalSeatsToCreate + "-seat layout exceeds the venue's capacity of " + venue.getCapacity() + ".");
        }

        Event event = Event.builder()
                .title(request.getTitle().strip())
                .venue(venue)
                .date(request.getDate())
                .time(request.getTime())
                .description(request.getDescription() == null ? null : request.getDescription().strip())
                .status(Event.ACTIVE)
                .build();

        event = eventRepository.save(event);

        List<Seat> seats = new ArrayList<>((int) totalSeatsToCreate);
        double displayPrice = BigDecimal.valueOf(seatPrice, 2).doubleValue();
        for (int r = 1; r <= request.getRows(); r++) {
            String row = rowLabel(r);
            for (int c = 1; c <= request.getCols(); c++) {
                Seat seat = Seat.builder()
                        .eventId(event.getId())
                        .seatNumber(row + c)
                        .price(displayPrice)
                        .status(SeatStatus.AVAILABLE)
                        .build();
                seat.setPriceMinor(seatPrice);
                seats.add(seat);
            }
        }
        seatRepository.saveAll(seats);

        return event;
    }

    private static String rowLabel(int row) {
        var label = new StringBuilder();
        for (int index = row; index > 0; index = (index - 1) / 26) {
            label.append((char) ('A' + (index - 1) % 26));
        }
        return label.reverse().toString();
    }

    public List<Event> getAllEvents() {
        return eventRepository.findByStatus(Event.ACTIVE);
    }

    public Event getEventById(Long id) {
        return eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
    }

    public List<Event> searchEvents(String query) {
        return eventRepository.findByStatusAndTitleContainingIgnoreCase(Event.ACTIVE, query);
    }

    @Transactional
    public void retireEvent(Long id) {
        Event event = eventRepository.lockForRetirement(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found."));
        if (Event.RETIRED.equals(event.getStatus())) return;
        if (seatRepository.countActiveHolds(id, SeatStatus.HELD, Instant.now()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An active reservation is holding seats. Try again after checkout completes or the hold expires.");
        }
        event.setStatus(Event.RETIRED);
    }
}
