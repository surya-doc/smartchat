package com.smartchat.smartchat.billing;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Razorpay's two signatures, both a hex HMAC-SHA256:
 * <ul>
 *   <li>checkout result: of {@code order_id + "|" + payment_id}, keyed with the API key secret</li>
 *   <li>webhooks: of the raw request body, keyed with the webhook secret
 *       (header {@code X-Razorpay-Signature})</li>
 * </ul>
 * Compared in constant time, so response timing reveals nothing about the expected value.
 */
public final class RazorpaySignatures {

    private RazorpaySignatures() {
    }

    /** The order id must be the one from our database, not the one the browser sent back. */
    public static boolean paymentSignatureValid(String orderId, String paymentId, String signature, String keySecret) {
        if (orderId == null || paymentId == null) {
            return false;
        }
        return matches(sign((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8), keySecret), signature);
    }

    public static boolean webhookSignatureValid(byte[] body, String signature, String webhookSecret) {
        return body != null && matches(sign(body, webhookSecret), signature);
    }

    static String sign(byte[] message, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    private static boolean matches(String expected, String actual) {
        if (actual == null || actual.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                actual.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }
}
