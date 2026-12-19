package com.seatsync.bookingservice.service;

import com.seatsync.bookingservice.model.Payment;
import com.seatsync.bookingservice.model.PaymentStatus;
import com.seatsync.bookingservice.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PaymentRecovery {
    private static final Logger log = LoggerFactory.getLogger(PaymentRecovery.class);
    private final PaymentRepository attempts;
    private final PaymentService payments;
    private long cursor;

    public PaymentRecovery(PaymentRepository attempts, PaymentService payments) {
        this.attempts = attempts;
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${seatsync.payment-recovery.delay-ms:5000}")
    public void reconcile() {
        List<Payment> batch = attempts.findTop10ByStatusAndIdGreaterThanOrderByIdAsc(PaymentStatus.PENDING, cursor);
        if (batch.isEmpty()) {
            cursor = 0;
            return;
        }
        for (Payment payment : batch) {
            cursor = payment.getId();
            try {
                payments.completePayment(payment.getBookingId(), payment.getId());
            } catch (RuntimeException ex) {
                log.warn("Recovery will retry payment {} for booking {}: {}", payment.getId(),
                        payment.getBookingId(), ex.getClass().getSimpleName());
            }
        }
    }
}
