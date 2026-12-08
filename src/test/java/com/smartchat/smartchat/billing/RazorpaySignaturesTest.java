package com.smartchat.smartchat.billing;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Expected values computed independently with Python's hmac module. */
class RazorpaySignaturesTest {

    private static final String PAYMENT_SIGNATURE = "341ee9277ff7cc1a5023da778d164f61abd1b9a4921d6ca78243c8053eb1b70d";
    private static final String WEBHOOK_SIGNATURE = "d580eb70f232d2c70bc49bd424ca1b069a2e051844c8e790a41b68ffb6a7d48a";

    @Test
    void acceptsTheCheckoutSignatureForOrderAndPayment() {
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_RzpTest456", PAYMENT_SIGNATURE, "test_key_secret")).isTrue();
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_RzpTest456", PAYMENT_SIGNATURE.toUpperCase(), "test_key_secret")).isTrue();
    }

    @Test
    void rejectsAnyOtherOrderPaymentSecretOrSignature() {
        assertThat(RazorpaySignatures.paymentSignatureValid("order_Other", "pay_RzpTest456", PAYMENT_SIGNATURE, "test_key_secret")).isFalse();
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_Other", PAYMENT_SIGNATURE, "test_key_secret")).isFalse();
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_RzpTest456", PAYMENT_SIGNATURE, "other_secret")).isFalse();
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_RzpTest456", "", "test_key_secret")).isFalse();
        assertThat(RazorpaySignatures.paymentSignatureValid("order_RzpTest123", "pay_RzpTest456", null, "test_key_secret")).isFalse();
        assertThat(RazorpaySignatures.paymentSignatureValid(null, "pay_RzpTest456", PAYMENT_SIGNATURE, "test_key_secret")).isFalse();
    }

    @Test
    void checksWebhookSignaturesOverTheExactBytes() {
        byte[] body = "{\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);

        assertThat(RazorpaySignatures.webhookSignatureValid(body, WEBHOOK_SIGNATURE, "webhook_secret_value")).isTrue();
        assertThat(RazorpaySignatures.webhookSignatureValid("{\"event\": \"payment.captured\"}".getBytes(StandardCharsets.UTF_8),
                WEBHOOK_SIGNATURE, "webhook_secret_value")).as("one extra space").isFalse();
        assertThat(RazorpaySignatures.webhookSignatureValid(body, WEBHOOK_SIGNATURE, "another_secret")).isFalse();
    }
}
