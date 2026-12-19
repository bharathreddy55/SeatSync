package com.seatsync.bookingservice.service;

import com.seatsync.bookingservice.dto.BookingRequest;
import com.seatsync.bookingservice.dto.BookingResponse;
import com.seatsync.bookingservice.model.Booking;
import com.seatsync.bookingservice.model.BookingStatus;
import com.seatsync.bookingservice.repository.BookingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class BookingServiceTests {

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private InventoryStatusClient inventory;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private TransactionStatus transactionStatus;

    private BookingService bookingService;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        bookingService = new BookingService(bookingRepository, inventory, transactionManager);
    }

    @Test
    public void testCreateBooking_Success() {
        BookingRequest request = new BookingRequest();
        request.setUserId(1L);
        request.setEventId(2L);
        request.setSeatId(3L);

        Instant expiresAt = Instant.now().plusSeconds(300);
        when(inventory.hold(eq(3L), eq(2L), any(UUID.class)))
                .thenReturn(new InventoryStatusClient.HoldResponse(expiresAt, 4599L, "USD"));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking saved = invocation.getArgument(0);
            saved.setId(100L);
            return saved;
        });

        BookingResponse response = bookingService.createBooking(request);

        assertNotNull(response);
        assertEquals(100L, response.getId());
        assertEquals("PENDING", response.getStatus());
        assertEquals(expiresAt, response.getExpiresAt());
        assertEquals(4599L, response.getPriceMinor());
        assertEquals("USD", response.getCurrency());

        verify(inventory).hold(eq(3L), eq(2L), any(UUID.class));
        verify(bookingRepository, times(1)).save(any(Booking.class));
    }

    @Test
    public void testCreateBooking_SeatUnavailable_ThrowsException() {
        BookingRequest request = new BookingRequest();
        request.setUserId(1L);
        request.setEventId(2L);
        request.setSeatId(3L);

        when(inventory.hold(eq(3L), eq(2L), any(UUID.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

        assertThrows(ResponseStatusException.class, () -> {
            bookingService.createBooking(request);
        });

        verify(bookingRepository, never()).save(any(Booking.class));
    }

    @Test
    public void testCancelBooking_Success() {
        Long bookingId = 100L;
        Booking booking = Booking.builder()
                .id(bookingId)
                .userId(1L)
                .eventId(2L)
                .seatId(3L)
                .status(BookingStatus.PENDING)
                .build();

        UUID holdId = UUID.randomUUID();
        booking.setHoldId(holdId);
        booking.setExpiresAt(Instant.now().plusSeconds(300));
        when(bookingRepository.findReservationForUpdate(bookingId)).thenReturn(List.of(booking));

        BookingResponse response = bookingService.cancelBooking(bookingId, 1L);

        assertNotNull(response);
        assertEquals("CANCELLED", response.getStatus());
        verify(inventory).updateBookings(List.of(booking), InventoryStatusClient.Status.AVAILABLE);
    }
}
