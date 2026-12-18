package com.florafusion.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "payment_attempts")
@Getter @Setter @NoArgsConstructor
public class PaymentAttempt {
    @Id
    @Column(name = "gateway_order_id", length = 100)
    private String gatewayOrderId;
    @Column(name = "checkout_hash", nullable = false, length = 64)
    private String checkoutHash;
    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "consumed_at")
    private Instant consumedAt;
    @Column(name = "payment_id", unique = true, length = 100)
    private String paymentId;
    @Column(name = "order_number", length = 100)
    private String orderNumber;
}
