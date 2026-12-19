package com.seatsync.bookingservice.service;

import com.seatsync.bookingservice.dto.BookingRequest;
import com.seatsync.bookingservice.dto.BookingResponse;
import com.seatsync.bookingservice.dto.ReservationRequest;
import com.seatsync.bookingservice.model.Booking;
import com.seatsync.bookingservice.model.BookingStatus;
import com.seatsync.bookingservice.repository.BookingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class BookingService {
    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository bookingRepository;
    private final InventoryStatusClient inventory;
    private final TransactionTemplate transactionTemplate;

    public BookingService(BookingRepository bookingRepository, InventoryStatusClient inventory,
                          PlatformTransactionManager transactionManager) {
        this.bookingRepository = bookingRepository;
        this.inventory = inventory;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public BookingResponse createBooking(BookingRequest request) {
        UUID holdId = UUID.randomUUID();
        var quote = inventory.hold(request.getSeatId(), request.getEventId(), holdId);
        try {
            Booking booking = Booking.builder()
                    .userId(request.getUserId())
                    .eventId(request.getEventId())
                    .seatId(request.getSeatId())
                    .status(BookingStatus.PENDING)
                    .build();
            booking.setHoldId(holdId);
            booking.setExpiresAt(quote.expiresAt());
            booking.setQuotedPrice(quote.priceMinor(), quote.currency());
            return mapToResponse(bookingRepository.save(booking));
        } catch (RuntimeException ex) {
            try {
                inventory.update(request.getSeatId(), request.getEventId(), holdId, InventoryStatusClient.Status.AVAILABLE);
            } catch (RuntimeException releaseFailure) {
                log.warn("Could not release seat {} after booking creation failed: {}", request.getSeatId(),
                        releaseFailure.getClass().getSimpleName());
            }
            throw ex;
        }
    }

    public ReservationResponse createReservation(ReservationRequest request, Long userId) {
        List<Long> seatIds = request.seatIds().stream().distinct().sorted().toList();
        if (seatIds.size() != request.seatIds().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each seat can appear only once in a reservation.");
        }
        UUID holdId = UUID.randomUUID();
        var quote = inventory.holdReservation(seatIds, request.eventId(), holdId);
        try {
            return transactionTemplate.execute(status -> {
                List<Booking> seats = quote.seats().stream().map(seat -> {
                    Booking booking = Booking.builder()
                            .userId(userId)
                            .eventId(request.eventId())
                            .seatId(seat.seatId())
                            .status(BookingStatus.PENDING)
                            .build();
                    booking.setHoldId(holdId);
                    booking.setExpiresAt(quote.expiresAt());
                    booking.setQuotedPrice(seat.priceMinor(), quote.currency());
                    return booking;
                }).toList();
                List<Booking> saved = bookingRepository.saveAll(seats);
                Long reservationId = saved.get(0).getId();
                saved.forEach(booking -> booking.setReservationId(reservationId));
                return reservationResponse(saved);
            });
        } catch (RuntimeException ex) {
            try {
                inventory.updateReservation(seatIds, request.eventId(), holdId, InventoryStatusClient.Status.AVAILABLE);
            } catch (RuntimeException releaseFailure) {
                log.warn("Could not release reservation {} after booking creation failed: {}", holdId,
                        releaseFailure.getClass().getSimpleName());
            }
            throw ex;
        }
    }

    public ReservationResponse getReservation(Long id, Long userId) {
        Booking leader = bookingRepository.findReservationLeaderId(id).flatMap(bookingRepository::findById)
                .filter(booking -> userId.equals(booking.getUserId()))
                .orElseThrow(BookingService::notFound);
        return reservationResponse(bookingRepository.reservationMembers(leader));
    }

    private ReservationResponse reservationResponse(List<Booking> seats) {
        return new ReservationResponse(seats.get(0).getId(), seats.stream().map(this::mapToResponse).toList());
    }

    public List<BookingResponse> getAllBookings() {
        return bookingRepository.findAll().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public List<BookingResponse> getBookingsByUserId(Long userId) {
        return bookingRepository.findByUserId(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public BookingResponse getBookingById(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found."));
        return mapToResponse(booking);
    }

    public BookingResponse cancelBooking(Long id, Long userId) {
        Booking booking = transactionTemplate.execute(status -> {
            List<Booking> seats = bookingRepository.findReservationForUpdate(id);
            if (seats.isEmpty() || !userId.equals(seats.get(0).getUserId())) throw notFound();
            Booking requested = seats.stream().filter(seat -> id.equals(seat.getId())).findFirst()
                    .orElseThrow(BookingService::notFound);
            if (seats.stream().allMatch(seat -> seat.getStatus() == BookingStatus.CANCELLED)) return requested;
            if (seats.stream().anyMatch(seat -> seat.getStatus() == BookingStatus.PENDING && seat.getPaymentId() != null)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A payment is already being confirmed.");
            }
            if (seats.stream().anyMatch(seat -> seat.getStatus() != BookingStatus.PENDING || seat.getHoldId() == null)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active reservations can be cancelled.");
            }
            inventory.updateBookings(seats, InventoryStatusClient.Status.AVAILABLE);
            seats.forEach(seat -> seat.setStatus(BookingStatus.CANCELLED));
            return requested;
        });
        return mapToResponse(booking);
    }

    private BookingResponse mapToResponse(Booking booking) {
        String status = booking.getStatus().name();
        if (booking.getStatus() == BookingStatus.PENDING) {
            if (booking.getPaymentId() != null) {
                status = "PAYMENT_PENDING";
            } else if (booking.getExpiresAt() == null || !booking.getExpiresAt().isAfter(Instant.now())) {
                status = "EXPIRED";
            }
        }
        BookingResponse response = BookingResponse.builder()
                .id(booking.getId())
                .userId(booking.getUserId())
                .eventId(booking.getEventId())
                .seatId(booking.getSeatId())
                .paymentId(booking.getPaymentId())
                .status(status)
                .bookingTime(booking.getBookingTime())
                .expiresAt(booking.getExpiresAt())
                .build();
        response.setQuotedPrice(booking.getPriceMinor(), booking.getCurrency());
        response.setReservationId(booking.getReservationId() == null ? booking.getId() : booking.getReservationId());
        return response;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found.");
    }

    public record ReservationResponse(Long id, List<BookingResponse> bookings) {}
}
