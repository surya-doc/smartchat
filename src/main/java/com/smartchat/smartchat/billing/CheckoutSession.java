package com.smartchat.smartchat.billing;

/** A hosted payment page: its provider id and where to send the user. */
public record CheckoutSession(String id, String url) {
}
