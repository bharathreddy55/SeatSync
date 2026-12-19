package com.seatsync.bookingservice.service;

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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.time.Instant;

@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final BookingNotificationRepository notifications;
    private final InventoryStatusClient inventory;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(PaymentRepository paymentRepository, BookingRepository bookingRepository,
                          BookingNotificationRepository notifications, InventoryStatusClient inventory,
                          PlatformTransactionManager transactionManager) {
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.notifications = notifications;
        this.inventory = inventory;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public PaymentResponse processPayment(PaymentRequest request, String idempotencyKey, Long userId, String email) {
        Payment attempt = transactionTemplate.execute(status -> {
            List<Booking> seats = bookingRepository.findReservationForUpdate(request.getBookingId());
            if (seats.isEmpty() || !userId.equals(seats.get(0).getUserId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found.");
            }
            Booking booking = seats.get(0);

            var previous = paymentRepository.findByIdempotencyKey(idempotencyKey);
            if (previous.isPresent()) {
                Payment payment = previous.get();
                if (!Objects.equals(booking.getId(), payment.getBookingId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "This payment request does not match the original payment.");
                }
                return payment;
            }

            if (seats.stream().anyMatch(seat -> seat.getStatus() != BookingStatus.PENDING)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Booking is no longer pending.");
            }
            if (seats.stream().anyMatch(seat -> seat.getPaymentId() != null)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A payment is already being confirmed.");
            }
            Instant now = Instant.now();
            if (seats.stream().anyMatch(seat -> seat.getHoldId() == null || seat.getExpiresAt() == null
                    || !seat.getExpiresAt().isAfter(now))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The seat hold has expired.");
            }
            if (seats.stream().anyMatch(seat -> seat.getPriceMinor() == null || seat.getPriceMinor() <= 0
                    || seat.getPriceMinor() > Integer.MAX_VALUE || !"USD".equals(seat.getCurrency()))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "This reservation has no saved price. Cancel it and reserve the seat again.");
            }
            long amountMinor = seats.stream().mapToLong(Booking::getPriceMinor).sum();
            double legacyAmount = BigDecimal.valueOf(amountMinor, 2).doubleValue();
            Payment newPayment = Payment.builder()
                    .bookingId(booking.getId())
                    .amount(legacyAmount)
                    .status(PaymentStatus.PENDING)
                    .idempotencyKey(idempotencyKey)
                    .build();
            newPayment.setQuotedAmount(amountMinor, booking.getCurrency());

            newPayment = paymentRepository.save(newPayment);
            Long paymentId = newPayment.getId();
            seats.forEach(seat -> seat.setPaymentId(paymentId));
            notifications.save(new BookingNotification(seats, email, legacyAmount, amountMinor));
            return newPayment;
        });

        if (attempt.getStatus() != PaymentStatus.PENDING) return mapToResponse(attempt);
        PaymentResponse pendingResponse = mapToResponse(attempt);
        try {
            return mapToResponse(completePayment(attempt.getBookingId(), attempt.getId()));
        } catch (RuntimeException ex) {
            log.warn("Payment {} could not be finalized and remains eligible for recovery: {}",
                    attempt.getId(), ex.getClass().getSimpleName());
            return pendingResponse;
        }
    }

    public Payment completePayment(Long bookingId, Long paymentId) {
        return transactionTemplate.execute(status -> {
            List<Booking> seats = bookingRepository.findReservationForUpdate(bookingId);
            if (seats.isEmpty()) throw new IllegalStateException("Reservation no longer exists.");
            Payment payment = paymentRepository.findById(paymentId).orElseThrow();
            if (!Objects.equals(bookingId, payment.getBookingId())) {
                throw new IllegalStateException("Payment belongs to a different booking.");
            }
            if (payment.getStatus() != PaymentStatus.PENDING) return payment;
            if (seats.stream().anyMatch(seat -> seat.getStatus() != BookingStatus.PENDING
                    || !Objects.equals(seat.getPaymentId(), paymentId))) {
                throw new IllegalStateException("Pending payment does not match the booking.");
            }

            try {
                // Inventory accepts this again if this exact hold was already confirmed.
                inventory.updateBookings(seats, InventoryStatusClient.Status.BOOKED);
            } catch (InventoryStatusClient.SeatUnavailableException ex) {
                payment.setStatus(PaymentStatus.FAILED);
                seats.forEach(seat -> seat.setStatus(BookingStatus.FAILED));
                notifications.findById(bookingId).ifPresent(notifications::delete);
                return payment;
            }
            payment.setTransactionId("TXN-" + UUID.randomUUID());
            payment.setStatus(PaymentStatus.SUCCESS);
            seats.forEach(seat -> seat.setStatus(BookingStatus.CONFIRMED));
            notifications.findById(bookingId).ifPresent(notification -> notification.makeReady(Instant.now()));
            return payment;
        });
    }

    private PaymentResponse mapToResponse(Payment payment) {
        PaymentResponse response = PaymentResponse.builder()
                .id(payment.getId())
                .bookingId(payment.getBookingId())
                .amount(payment.getAmount())
                .status(payment.getStatus().name())
                .transactionId(payment.getTransactionId())
                .idempotencyKey(payment.getIdempotencyKey())
                .partialCardNumber(payment.getPartialCardNumber())
                .paymentTime(payment.getPaymentTime())
                .build();
        response.setQuotedAmount(payment.getAmountMinor(), payment.getCurrency());
        return response;
    }
}
