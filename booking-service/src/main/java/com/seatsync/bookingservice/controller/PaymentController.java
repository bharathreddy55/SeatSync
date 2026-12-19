package com.seatsync.bookingservice.controller;

import com.seatsync.bookingservice.dto.PaymentRequest;
import com.seatsync.bookingservice.dto.PaymentResponse;
import com.seatsync.bookingservice.model.PaymentStatus;
import com.seatsync.bookingservice.security.BookingAccess;
import com.seatsync.bookingservice.service.PaymentService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;
    private final BookingAccess access;

    public PaymentController(PaymentService paymentService, BookingAccess access) {
        this.paymentService = paymentService;
        this.access = access;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> processPayment(
            @Valid @RequestBody PaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    ) {
        var caller = access.authenticate(authorization);
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 255) {
            return ResponseEntity.badRequest().build();
        }
        PaymentResponse payment = paymentService.processPayment(request, idempotencyKey, caller.userId(), caller.email());
        return PaymentStatus.PENDING.name().equals(payment.getStatus())
                ? ResponseEntity.accepted().body(payment) : ResponseEntity.ok(payment);
    }
}
