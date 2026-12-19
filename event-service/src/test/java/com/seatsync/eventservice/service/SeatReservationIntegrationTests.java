package com.seatsync.eventservice.service;

import com.seatsync.eventservice.model.Seat;
import com.seatsync.eventservice.model.SeatStatus;
import com.seatsync.eventservice.repository.SeatRepository;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@Testcontainers
@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.cache.type=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(SeatService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SeatReservationIntegrationTests {
    private static final long EVENT_ID = 41L;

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

    @BeforeEach
    void clearInventory() {
        seats.deleteAllInBatch();
    }

    @Test
    void rollsBackAvailableSeatWhenAnotherSeatInTheGroupIsHeld() {
        Long available = createSeat("A1");
        Long held = createSeat("A2");
        UUID original = UUID.randomUUID();
        inventory.updateReservation(List.of(held), EVENT_ID, original, SeatStatus.HELD);

        var rejected = assertThrows(ResponseStatusException.class, () ->
                inventory.updateReservation(List.of(available, held), EVENT_ID, UUID.randomUUID(), SeatStatus.HELD));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(SeatStatus.AVAILABLE, inventory.getSeatById(available).getStatus());
        assertEquals(original, inventory.getSeatById(held).getHoldId());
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
            inventory.updateReservation(ids, EVENT_ID, holdId, SeatStatus.HELD);
            return true;
        } catch (ResponseStatusException ex) {
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
            return false;
        }
    }

    private Long createSeat(String label) {
        return seats.saveAndFlush(Seat.builder().eventId(EVENT_ID).seatNumber(label)
                .price(12.50).status(SeatStatus.AVAILABLE).build()).getId();
    }
}
