package com.smartchat.smartchat.billing;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RazorpayClientTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private FakeRazorpay razorpay;
    private RazorpayClient client;

    @BeforeEach
    void start() throws Exception {
        razorpay = new FakeRazorpay();
        client = new RazorpayClient(razorpay.settings(null), json);
    }

    @AfterEach
    void stop() {
        razorpay.close();
    }

    @Test
    void createsAnOrderWithBasicAuthAndTheAmountInPaise() {
        razorpay.respond("POST /v1/orders", 200, "{\"id\":\"order_ABC\",\"amount\":19900,\"currency\":\"INR\",\"status\":\"created\"}");

        String orderId = client.createOrder(19900, "INR", "smartchat-42", Map.of("payment_id", "42"));

        assertThat(orderId).isEqualTo("order_ABC");
        FakeRazorpay.Request request = razorpay.requests.get(0);
        assertThat(request.authorization()).isEqualTo("Basic " + Base64.getEncoder()
                .encodeToString("rzp_test_key:test_key_secret".getBytes(StandardCharsets.UTF_8)));
        JsonNode body = json.readTree(request.body());
        assertThat(body.get("amount").asLong()).isEqualTo(19900);
        assertThat(body.get("currency").asString()).isEqualTo("INR");
        assertThat(body.get("receipt").asString()).isEqualTo("smartchat-42");
        assertThat(body.get("notes").get("payment_id").asString()).isEqualTo("42");
    }

    @Test
    void readsAndCapturesPayments() {
        razorpay.respond("GET /v1/payments/pay_1", 200,
                "{\"id\":\"pay_1\",\"order_id\":\"order_ABC\",\"status\":\"authorized\",\"amount\":19900,\"currency\":\"INR\"}");
        razorpay.respond("POST /v1/payments/pay_1/capture", 200,
                "{\"id\":\"pay_1\",\"order_id\":\"order_ABC\",\"status\":\"captured\",\"amount\":19900,\"currency\":\"INR\"}");

        RazorpayClient.RazorpayPayment payment = client.fetchPayment("pay_1");
        assertThat(payment.orderId()).isEqualTo("order_ABC");
        assertThat(payment.captured()).isFalse();

        RazorpayClient.RazorpayPayment captured = client.capture("pay_1", 19900, "INR");
        assertThat(captured.captured()).isTrue();
        assertThat(json.readTree(razorpay.requests.get(1).body()).get("amount").asLong()).isEqualTo(19900);
    }

    @Test
    void reportsRefusedCallsWithRazorpaysReason() {
        razorpay.respond("POST /v1/orders", 400, "{\"error\":{\"code\":\"BAD_REQUEST_ERROR\",\"description\":\"The amount must be atleast INR 1.00\"}}");

        assertThatThrownBy(() -> client.createOrder(0, "INR", "r", Map.of()))
                .isInstanceOf(RazorpayClient.RazorpayException.class)
                .hasMessageContaining("400")
                .hasMessageContaining("The amount must be atleast INR 1.00");
    }

    @Test
    void reportsRejectedKeys() {
        razorpay.respond("POST /v1/orders", 401, "{\"error\":{\"description\":\"Authentication failed\"}}");

        assertThatThrownBy(() -> client.createOrder(100, "INR", "r", Map.of()))
                .isInstanceOf(RazorpayClient.RazorpayException.class)
                .hasMessageContaining("401");
    }

    @Test
    void gatewayTurnsAFailedOrderIntoAFriendlyMessage() {
        razorpay.respond("POST /v1/orders", 500, "{}");
        RazorpayPaymentGateway gateway = new RazorpayPaymentGateway(client, true);
        com.smartchat.smartchat.entity.Payment payment = com.smartchat.smartchat.entity.Payment.builder().id(7L).build();

        assertThatThrownBy(() -> gateway.createCheckout(payment, null, PremiumPlan.PREMIUM_MONTH))
                .isInstanceOf(com.smartchat.smartchat.exception.ConflictException.class)
                .hasMessageContaining("couldn't be opened");
    }
}
