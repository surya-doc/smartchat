package com.smartchat.smartchat.dto.billing;

/**
 * How to pay. With Stripe or the simulated checkout, send the user to {@code checkoutUrl}; with
 * Razorpay there is no page to go to: open Razorpay's checkout in the app with {@code razorpay}.
 */
public record CheckoutResponse(Long paymentId, String checkoutUrl, RazorpayCheckoutResponse razorpay) {
}
