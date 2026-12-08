package com.smartchat.smartchat.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** One checkout attempt. It starts PENDING and only the payment provider's webhook completes it. */
@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Provider provider;

    @Column(nullable = false, length = 30)
    private String plan;

    /** In the currency's smallest unit (paise), like Stripe's amounts. Integers avoid rounding errors. */
    @Column(nullable = false)
    private Integer amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    /** The provider's checkout session id (Stripe: "cs_..."). Webhooks refer to the payment by it. */
    @Column(nullable = false, unique = true)
    private String checkoutSessionId;

    @Column(length = 1000)
    private String checkoutUrl;

    /** The provider's id for the actual payment (Razorpay "pay_..."), once paid. */
    @Column(length = 100)
    private String providerPaymentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private PaymentStatus status = PaymentStatus.PENDING;

    private LocalDateTime paidAt;

    /** The Premium period this payment bought (set when it completes). */
    private LocalDateTime premiumFrom;

    private LocalDateTime premiumUntil;

    @CreationTimestamp
    private LocalDateTime createdAt;

    public enum PaymentStatus {
        PENDING, COMPLETED, FAILED, EXPIRED
    }

    public enum Provider {
        SIMULATED, STRIPE, RAZORPAY
    }
}
