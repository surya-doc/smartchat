package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.exception.BadRequestException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Stripe's webhook signature scheme (stripe.com/docs/webhooks#verify-manually).
 *
 * <p>Header: {@code Stripe-Signature: t=1733500000,v1=5257a869...}. {@code v1} is the hex
 * HMAC-SHA256 of {@code "<t>.<raw request body>"} keyed with the endpoint's secret. Checking it
 * proves the request came from someone who knows the secret and that the body wasn't changed;
 * rejecting old timestamps stops a captured request from being replayed later.
 */
public final class WebhookSignature {

    public static final String HEADER = "Stripe-Signature";
    public static final long DEFAULT_TOLERANCE_SECONDS = 300;

    private WebhookSignature() {
    }

    public static String header(byte[] payload, String secret, long timestamp) {
        return "t=" + timestamp + ",v1=" + compute(payload, secret, timestamp);
    }

    /** @throws BadRequestException if the header is missing, malformed, too old or doesn't match */
    public static void verify(byte[] payload, String header, String secret, long nowEpochSeconds, long toleranceSeconds) {
        if (header == null || header.isBlank()) {
            throw invalid();
        }
        Long timestamp = null;
        List<String> signatures = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] keyValue = part.trim().split("=", 2);
            if (keyValue.length != 2) {
                continue;
            }
            if ("t".equals(keyValue[0])) {
                try {
                    timestamp = Long.parseLong(keyValue[1]);
                } catch (NumberFormatException e) {
                    throw invalid();
                }
            } else if ("v1".equals(keyValue[0])) {
                signatures.add(keyValue[1]); // several during a secret rotation: any may match
            }
        }
        if (timestamp == null || signatures.isEmpty() || Math.abs(nowEpochSeconds - timestamp) > toleranceSeconds) {
            throw invalid();
        }

        byte[] expected = compute(payload, secret, timestamp).getBytes(StandardCharsets.US_ASCII);
        for (String signature : signatures) {
            if (MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII))) {
                return;
            }
        }
        throw invalid();
    }

    private static String compute(byte[] payload, String secret, long timestamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(mac.doFinal(payload));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    private static BadRequestException invalid() {
        return new BadRequestException("Invalid webhook signature.");
    }
}
