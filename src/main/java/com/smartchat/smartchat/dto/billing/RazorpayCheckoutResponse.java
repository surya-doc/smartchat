package com.smartchat.smartchat.dto.billing;

/**
 * The options for Razorpay's checkout.js. Everything here is safe to show: the key id is public
 * (the key secret never leaves the server).
 *
 * @param orderId Razorpay's order ("order_..."), created on the server for this payment
 * @param amount  in paise
 */
public record RazorpayCheckoutResponse(
        String keyId,
        String orderId,
        long amount,
        String currency,
        String name,
        String description,
        String prefillName,
        String prefillEmail
) {
}
