package com.seatsync.eventservice.service;

import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.model.Event;
import com.seatsync.eventservice.model.Venue;
import com.seatsync.eventservice.dto.EventRequest;
import com.seatsync.eventservice.exception.RequestFieldException;
import com.seatsync.eventservice.repository.EventRepository;
import com.seatsync.eventservice.repository.SeatRepository;
import com.seatsync.eventservice.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@Testcontainers
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({SeatService.class, EventService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SeatReservationIntegrationTests {
    private Long eventId;

    @Container
    private static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private SeatRepository seats;

    @Autowired
    private SeatService inventory;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private EventService events;

    @BeforeEach
    void clearInventory() {
        seats.deleteAllInBatch();
        eventRepository.deleteAllInBatch();
        venueRepository.deleteAllInBatch();
        Venue venue = venueRepository.saveAndFlush(new Venue(null, "Test venue", "Test city", 40));
        eventId = eventRepository.saveAndFlush(Event.builder().title("Test show").venue(venue)
                .date(LocalDate.of(2030, 1, 1)).time(LocalTime.NOON).status(Event.ACTIVE).build()).getId();
    }

    @Test
    void rollsBackAvailableSeatWhenAnotherSeatInTheGroupIsHeld() {
        Long available = createSeat("A1");
        Long held = createSeat("A2");
        UUID original = UUID.randomUUID();
        inventory.updateReservation(List.of(held), eventId, original, SeatStatus.HELD);

        var rejected = assertThrows(ResponseStatusException.class, () ->
                inventory.updateReservation(List.of(available, held), eventId, UUID.randomUUID(), SeatStatus.HELD));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(SeatStatus.AVAILABLE, inventory.getSeatById(available).getStatus());
        assertEquals(original, inventory.getSeatById(held).getHoldId());
    }

    @Test
    void retirementWaitsForCheckoutAndPreservesConfirmedTickets() {
        Long booked = createSeat("C1");
        Long free = createSeat("C2");
        UUID hold = UUID.randomUUID();
        inventory.updateReservation(List.of(booked), eventId, hold, SeatStatus.HELD);

        var blocked = assertThrows(ResponseStatusException.class, () -> events.retireEvent(eventId));
        assertEquals(HttpStatus.CONFLICT, blocked.getStatusCode());
        assertEquals(Event.ACTIVE, events.getEventById(eventId).getStatus());

        inventory.updateReservation(List.of(booked), eventId, hold, SeatStatus.BOOKED);
        events.retireEvent(eventId);
        events.retireEvent(eventId);

        assertTrue(events.getAllEvents().isEmpty());
        assertTrue(events.searchEvents("Test show").isEmpty());
        assertEquals(Event.RETIRED, events.getEventById(eventId).getStatus());
        assertEquals(SeatStatus.BOOKED, inventory.getSeatById(booked).getStatus());
        inventory.updateReservation(List.of(booked), eventId, hold, SeatStatus.BOOKED);
        var closed = assertThrows(ResponseStatusException.class, () ->
                inventory.updateReservation(List.of(free), eventId, UUID.randomUUID(), SeatStatus.HELD));
        assertEquals(HttpStatus.CONFLICT, closed.getStatusCode());
        assertEquals(SeatStatus.AVAILABLE, inventory.getSeatById(free).getStatus());
    }

    @Test
    void rejectsInvalidSchedulesAndLayoutsWithoutCreatingInventory() {
        EventRequest request = newEventRequest();

        request.setDate(LocalDate.now(ZoneOffset.UTC).minusDays(1));
        assertEquals("date", assertThrows(RequestFieldException.class, () -> events.createEvent(request)).getField());
        request.setDate(LocalDate.now(ZoneOffset.UTC).plusDays(1));
        request.setPrice(new BigDecimal("17.999"));
        assertEquals("price", assertThrows(RequestFieldException.class, () -> events.createEvent(request)).getField());
        request.setPrice(new BigDecimal("17.99"));

        request.setVenueId(Long.MAX_VALUE);
        assertEquals("venueId", assertThrows(RequestFieldException.class, () -> events.createEvent(request)).getField());
        request.setVenueId(events.getEventById(eventId).getVenue().getId());

        request.setRows(100);
        request.setCols(200);
        var overLimit = assertThrows(RequestFieldException.class, () -> events.createEvent(request));
        assertTrue(overLimit.getReason().contains("10,000"));
        request.setRows(6);
        request.setCols(7);
        var overCapacity = assertThrows(RequestFieldException.class, () -> events.createEvent(request));
        assertTrue(overCapacity.getReason().contains("capacity of 40"));
        assertEquals(1, eventRepository.count());
        assertEquals(0, seats.count());
    }

    @Test
    void acceptsExactlyVenueCapacityAndLabelsRowsBeyondZ() {
        EventRequest request = newEventRequest();
        request.setRows(40);
        request.setCols(1);

        var event = events.createEvent(request);
        var createdSeats = inventory.getSeatsByEventId(event.getId());
        assertEquals("Upcoming show", event.getTitle());
        assertEquals(40, createdSeats.size());
        assertTrue(createdSeats.stream().anyMatch(seat -> "AA1".equals(seat.getSeatNumber())));
        assertTrue(createdSeats.stream().allMatch(seat -> Long.valueOf(1799).equals(seat.getPriceMinor())));
    }

    private EventRequest newEventRequest() {
        EventRequest request = new EventRequest();
        request.setTitle("  Upcoming show  ");
        request.setVenueId(events.getEventById(eventId).getVenue().getId());
        request.setDate(LocalDate.now(ZoneOffset.UTC).plusDays(1));
        request.setTime(LocalTime.NOON);
        request.setPrice(new BigDecimal("17.99"));
        request.setRows(2);
        request.setCols(2);
        return request;
    }

    @Test
    void concurrentOverlappingReservationsLeaveOnlyTheWinningGroupHeld() throws Exception {
        Long left = createSeat("B1");
        Long shared = createSeat("B2");
        Long right = createSeat("B3");
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        var start = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var a = workers.submit(() -> holdAfterStart(start, List.of(left, shared), first));
            var b = workers.submit(() -> holdAfterStart(start, List.of(shared, right), second));
            start.countDown();

            boolean firstWon = a.get(15, TimeUnit.SECONDS);
            boolean secondWon = b.get(15, TimeUnit.SECONDS);
            assertNotEquals(firstWon, secondWon);
            UUID winner = firstWon ? first : second;
            Long winnerSeat = firstWon ? left : right;
            Long otherSeat = firstWon ? right : left;

            assertEquals(winner, inventory.getSeatById(shared).getHoldId());
            assertEquals(winner, inventory.getSeatById(winnerSeat).getHoldId());
            assertEquals(SeatStatus.AVAILABLE, inventory.getSeatById(otherSeat).getStatus());
        } finally {
            workers.shutdownNow();
        }
    }

    private boolean holdAfterStart(CountDownLatch start, List<Long> ids, UUID holdId) throws InterruptedException {
        assertTrue(start.await(5, TimeUnit.SECONDS));
        try {
            inventory.updateReservation(ids, eventId, holdId, SeatStatus.HELD);
            return true;
        } catch (ResponseStatusException ex) {
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
            return false;
        }
    }

    private Long createSeat(String label) {
        return seats.saveAndFlush(Seat.builder().eventId(eventId).seatNumber(label)
                .price(12.50).status(SeatStatus.AVAILABLE).build()).getId();
    }
}
