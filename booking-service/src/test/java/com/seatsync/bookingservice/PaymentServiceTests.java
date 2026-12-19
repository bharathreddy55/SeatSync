package com.seatsync.bookingservice;

import com.seatsync.bookingservice.dto.PaymentRequest;
import com.seatsync.bookingservice.dto.PaymentResponse;
import com.seatsync.bookingservice.model.Booking;
import com.seatsync.bookingservice.model.BookingNotification;
import com.seatsync.bookingservice.model.BookingStatus;
import com.seatsync.bookingservice.model.Payment;
import com.seatsync.bookingservice.model.PaymentStatus;
import com.seatsync.bookingservice.repository.BookingRepository;
import com.seatsync.bookingservice.repository.BookingNotificationRepository;
import com.seatsync.bookingservice.repository.PaymentRepository;
import com.seatsync.bookingservice.service.InventoryStatusClient;
import com.seatsync.bookingservice.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.LocalDateTime;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class PaymentServiceTests {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private BookingNotificationRepository notifications;

    @Mock
    private InventoryStatusClient inventory;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private TransactionStatus transactionStatus;

    private PaymentService paymentService;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        paymentService = new PaymentService(paymentRepository, bookingRepository,
                notifications, inventory, transactionManager);
    }

    @Test
    public void testProcessPayment_IdempotencyKey_ReturnsExistingResponse() {
        String key = "test-idempotency-key";
        PaymentRequest request = new PaymentRequest();
        request.setBookingId(1L);

        Payment existingPayment = Payment.builder()
                .id(99L)
                .bookingId(1L)
                .amount(100.0)
                .status(PaymentStatus.SUCCESS)
                .transactionId("TXN-12345")
                .idempotencyKey(key)
                .paymentTime(LocalDateTime.now())
                .build();

        when(bookingRepository.findReservationForUpdate(1L)).thenReturn(List.of(
                Booking.builder().id(1L).userId(10L).status(BookingStatus.CONFIRMED).build()));
        when(paymentRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existingPayment));

        PaymentResponse response = paymentService.processPayment(request, key, 10L, "customer@example.test");

        assertNotNull(response);
        assertEquals(99L, response.getId());
        assertEquals("TXN-12345", response.getTransactionId());
        assertEquals(PaymentStatus.SUCCESS.name(), response.getStatus());

        verify(bookingRepository).findReservationForUpdate(1L);
        verify(paymentRepository, never()).save(any(Payment.class));
        verifyNoInteractions(notifications);
    }

    @Test
    public void testProcessPayment_ConfirmsAllSeatsWithOnePayment() {
        String key = "new-idempotency-key";
        PaymentRequest request = new PaymentRequest();
        request.setBookingId(1L);

        Booking pendingBooking = Booking.builder()
                .id(1L)
                .userId(10L)
                .eventId(20L)
                .seatId(30L)
                .status(BookingStatus.PENDING)
                .build();

        when(paymentRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
        UUID holdId = UUID.randomUUID();
        pendingBooking.setHoldId(holdId);
        pendingBooking.setExpiresAt(Instant.now().plusSeconds(300));
        pendingBooking.setQuotedPrice(15049L, "USD");
        pendingBooking.setReservationId(1L);
        Booking secondSeat = Booking.builder()
                .id(2L).userId(10L).eventId(20L).seatId(31L).status(BookingStatus.PENDING).build();
        secondSeat.setHoldId(holdId);
        secondSeat.setExpiresAt(pendingBooking.getExpiresAt());
        secondSeat.setQuotedPrice(2050L, "USD");
        secondSeat.setReservationId(1L);
        var seats = List.of(pendingBooking, secondSeat);
        when(bookingRepository.findReservationForUpdate(1L)).thenReturn(seats);
        
        var stored = new java.util.concurrent.atomic.AtomicReference<Payment>();
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment payment = invocation.getArgument(0);
            payment.setId(500L);
            stored.set(payment);
            return payment;
        });
        when(paymentRepository.findById(500L)).thenAnswer(invocation -> Optional.of(stored.get()));

        var notice = new BookingNotification(seats, "customer@example.test", 170.99, 17099L);
        when(notifications.findById(1L)).thenReturn(Optional.of(notice));

        PaymentResponse response = paymentService.processPayment(request, key, 10L, "customer@example.test");

        assertNotNull(response);
        assertEquals(500L, response.getId());
        assertEquals(PaymentStatus.SUCCESS.name(), response.getStatus());
        assertEquals(17099L, response.getAmountMinor());
        assertEquals("USD", response.getCurrency());

        assertEquals(BookingStatus.CONFIRMED, secondSeat.getStatus());
        assertEquals(response.getId(), secondSeat.getPaymentId());
        verify(bookingRepository, times(2)).findReservationForUpdate(1L);
        var order = inOrder(paymentRepository, notifications, inventory);
        order.verify(paymentRepository).save(any(Payment.class));
        order.verify(notifications).save(any(BookingNotification.class));
        order.verify(inventory).updateBookings(seats, InventoryStatusClient.Status.BOOKED);
        order.verify(notifications).findById(1L);
        assertTrue(notice.isDue(Instant.now()));
    }
}
