package com.smartchat.smartchat.dto.billing;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * What Razorpay's checkout hands the app after a successful payment, plus our own payment id.
 * (The order id is taken from our database, not from here.)
 */
public record RazorpayVerifyRequest(
        @NotNull Long paymentId,
        @NotBlank String razorpayPaymentId,
        @NotBlank String razorpaySignature
) {
}
