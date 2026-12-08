package com.smartchat.smartchat.dto.billing;

/** Where to send the user to pay. */
public record CheckoutResponse(Long paymentId, String checkoutUrl) {
}
