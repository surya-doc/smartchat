package com.smartchat.smartchat.dto.billing;

import java.time.LocalDateTime;

/** One row of the user's transaction history. */
public record PaymentResponse(
        Long id,
        String plan,
        String planName,
        int amountMinor,
        String currency,
        String status,           // PENDING, COMPLETED, FAILED or EXPIRED
        String provider,
        String reference,        // the checkout session id, to quote to support
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime premiumFrom,
        LocalDateTime premiumUntil
) {
}
