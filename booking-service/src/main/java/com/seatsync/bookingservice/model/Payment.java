package com.seatsync.bookingservice.model;

import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
@EntityListeners(AuditingEntityListener.class)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(nullable = false)
    private Double amount;
    private Long amountMinor;
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "transaction_id")
    private String transactionId;

    @Convert(converter = EncryptionConverter.class)
    @Column(name = "partial_card_number")
    private String partialCardNumber;

    @Column(name = "idempotency_key", nullable = false, unique = true)
    private String idempotencyKey;

    @CreatedDate
    @Column(name = "payment_time", nullable = false, updatable = false)
    private LocalDateTime paymentTime;

    @LastModifiedDate
    @Column(name = "last_modified_at")
    private LocalDateTime lastModifiedAt;

    public Payment() {}

    public Payment(Long id, Long bookingId, Double amount, PaymentStatus status, String transactionId, String idempotencyKey, String partialCardNumber, LocalDateTime paymentTime) {
        this.id = id;
        this.bookingId = bookingId;
        this.amount = amount;
        this.status = status;
        this.transactionId = transactionId;
        this.idempotencyKey = idempotencyKey;
        this.partialCardNumber = partialCardNumber;
        this.paymentTime = paymentTime;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBookingId() { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }
    public Double getAmount() { return amount; }
    public void setAmount(Double amount) { this.amount = amount; }
    public Long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public void setQuotedAmount(Long amountMinor, String currency) {
        this.amountMinor = amountMinor;
        this.currency = currency;
    }
    public PaymentStatus getStatus() { return status; }
    public void setStatus(PaymentStatus status) { this.status = status; }
    public String getTransactionId() { return transactionId; }
    public void setTransactionId(String transactionId) { this.transactionId = transactionId; }
    public String getPartialCardNumber() { return partialCardNumber; }
    public void setPartialCardNumber(String partialCardNumber) { this.partialCardNumber = partialCardNumber; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public LocalDateTime getPaymentTime() { return paymentTime; }
    public void setPaymentTime(LocalDateTime paymentTime) { this.paymentTime = paymentTime; }

    public static PaymentBuilder builder() {
        return new PaymentBuilder();
    }

    public static class PaymentBuilder {
        private Long id;
        private Long bookingId;
        private Double amount;
        private PaymentStatus status;
        private String transactionId;
        private String idempotencyKey;
        private String partialCardNumber;
        private LocalDateTime paymentTime;

        public PaymentBuilder id(Long id) { this.id = id; return this; }
        public PaymentBuilder bookingId(Long bookingId) { this.bookingId = bookingId; return this; }
        public PaymentBuilder amount(Double amount) { this.amount = amount; return this; }
        public PaymentBuilder status(PaymentStatus status) { this.status = status; return this; }
        public PaymentBuilder transactionId(String transactionId) { this.transactionId = transactionId; return this; }
        public PaymentBuilder idempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; return this; }
        public PaymentBuilder partialCardNumber(String partialCardNumber) { this.partialCardNumber = partialCardNumber; return this; }
        public PaymentBuilder paymentTime(LocalDateTime paymentTime) { this.paymentTime = paymentTime; return this; }

        public Payment build() {
            return new Payment(id, bookingId, amount, status, transactionId, idempotencyKey, partialCardNumber, paymentTime);
        }
    }
}
