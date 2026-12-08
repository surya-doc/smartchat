package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.billing.RazorpayVerifyRequest;
import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ConflictException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.repository.PaymentRepository;
import com.smartchat.smartchat.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rules for trusting a Razorpay payment, against a fake Razorpay API. */
class RazorpayPaymentsTest {

    private static final String ORDER = "order_RzpTest123";
    private static final String PAY = "pay_RzpTest456";
    /** HMAC-SHA256(ORDER + "|" + PAY, "test_key_secret"), see RazorpaySignaturesTest. */
    private static final String SIGNATURE = "341ee9277ff7cc1a5023da778d164f61abd1b9a4921d6ca78243c8053eb1b70d";
    private static final String WEBHOOK_SECRET = "webhook_secret_value";

    private final JsonMapper json = JsonMapper.builder().build();
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final BillingService billing = mock(BillingService.class);
    private final UserService users = mock(UserService.class);
    private final User alice = User.builder().id(1L).email("alice@example.com").username("alice").build();
    private final Payment payment = Payment.builder()
            .id(42L).user(alice).provider(Payment.Provider.RAZORPAY).plan("PREMIUM_MONTH")
            .amountMinor(19900).currency("INR").checkoutSessionId(ORDER).build();

    private FakeRazorpay razorpay;
    private RazorpayPayments service;

    @BeforeEach
    void setUp() throws Exception {
        razorpay = new FakeRazorpay();
        service = service(razorpay.settings(WEBHOOK_SECRET));
        when(users.getByEmail("alice@example.com")).thenReturn(alice);
        when(payments.findForUpdateById(42L)).thenReturn(Optional.of(payment));
        when(payments.findForUpdateByCheckoutSessionId(ORDER)).thenReturn(Optional.of(payment));
    }

    @AfterEach
    void tearDown() {
        razorpay.close();
    }

    private RazorpayPayments service(AppProperties.Billing.Razorpay settings) {
        AppProperties properties = new AppProperties(null, null, null, null, null, null, null, null, null,
                new AppProperties.Billing("whsec_unused_here_0123456789", null, settings), null, null);
        return new RazorpayPayments(payments, billing, users, properties, json);
    }

    private static String remotePayment(String order, String status) {
        return "{\"id\":\"" + PAY + "\",\"order_id\":\"" + order + "\",\"status\":\"" + status
                + "\",\"amount\":19900,\"currency\":\"INR\"}";
    }

    private void verifyAsAlice(String signature) {
        service.verify(new RazorpayVerifyRequest(42L, PAY, signature), "alice@example.com");
    }

    // ---------- verify (checkout.js reported success) ----------

    @Test
    void aVerifiedPaymentIsCompletedWithTheAmountRazorpayReports() {
        razorpay.respond("GET /v1/payments/" + PAY, 200, remotePayment(ORDER, "captured"));

        verifyAsAlice(SIGNATURE);

        verify(billing).completePayment(payment, 19900, "INR", PAY);
    }

    @Test
    void anAuthorizedPaymentIsCapturedFirst() {
        razorpay.respond("GET /v1/payments/" + PAY, 200, remotePayment(ORDER, "authorized"))
                .respond("POST /v1/payments/" + PAY + "/capture", 200, remotePayment(ORDER, "captured"));

        verifyAsAlice(SIGNATURE);

        assertThat(razorpay.requests).extracting(FakeRazorpay.Request::path).contains("/v1/payments/" + PAY + "/capture");
        verify(billing).completePayment(payment, 19900, "INR", PAY);
    }

    @Test
    void aForgedSignatureIsRejectedWithoutAskingRazorpay() {
        assertThatThrownBy(() -> verifyAsAlice("0".repeat(64)))
                .isInstanceOf(BadRequestException.class);

        assertThat(razorpay.requests).isEmpty();
        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }

    @Test
    void aPaymentForAnotherOrderIsRejected() {
        razorpay.respond("GET /v1/payments/" + PAY, 200, remotePayment("order_SomeoneElse", "captured"));

        assertThatThrownBy(() -> verifyAsAlice(SIGNATURE)).isInstanceOf(BadRequestException.class);
        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }

    @Test
    void aPaymentThatHasntGoneThroughStaysPending() {
        razorpay.respond("GET /v1/payments/" + PAY, 200, remotePayment(ORDER, "failed"));

        assertThatThrownBy(() -> verifyAsAlice(SIGNATURE))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("hasn't gone through");
        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }

    @Test
    void razorpayBeingDownIsExplainedAndNothingChanges() {
        razorpay.respond("GET /v1/payments/" + PAY, 503, "{}");

        assertThatThrownBy(() -> verifyAsAlice(SIGNATURE))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("couldn't confirm the payment");
        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }

    @Test
    void anAlreadyCompletedPaymentIsJustReturned() {
        payment.setStatus(Payment.PaymentStatus.COMPLETED);

        verifyAsAlice(SIGNATURE);

        assertThat(razorpay.requests).isEmpty();
        verify(billing).toResponse(payment);
    }

    @Test
    void someoneElsesPaymentLooksMissing() {
        User mallory = User.builder().id(2L).email("mallory@example.com").build();
        when(users.getByEmail("mallory@example.com")).thenReturn(mallory);

        assertThatThrownBy(() -> service.verify(new RazorpayVerifyRequest(42L, PAY, SIGNATURE), "mallory@example.com"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void withoutRazorpayKeysTheEndpointsDontExist() {
        RazorpayPayments off = service(null);

        assertThatThrownBy(() -> off.verify(new RazorpayVerifyRequest(42L, PAY, SIGNATURE), "alice@example.com"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> off.handleWebhook(new byte[0], "x", "evt"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- webhook ----------

    private byte[] event(String type, String status) {
        return ("{\"entity\":\"event\",\"event\":\"" + type + "\",\"payload\":{\"payment\":{\"entity\":"
                + remotePayment(ORDER, status) + "}}}").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void aSignedCapturedEventCompletesThePayment() {
        byte[] body = event("payment.captured", "captured");
        when(payments.recordWebhookEvent("razorpay:evt_1", "payment.captured")).thenReturn(1);

        service.handleWebhook(body, RazorpaySignatures.sign(body, WEBHOOK_SECRET), "evt_1");

        verify(billing).completePayment(payment, 19900, "INR", PAY);
    }

    @Test
    void aRedeliveredEventIsSkipped() {
        byte[] body = event("order.paid", "captured");
        when(payments.recordWebhookEvent("razorpay:evt_1", "order.paid")).thenReturn(0);

        service.handleWebhook(body, RazorpaySignatures.sign(body, WEBHOOK_SECRET), "evt_1");

        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }

    @Test
    void anUnsignedEventIsRejected() {
        byte[] body = event("payment.captured", "captured");

        assertThatThrownBy(() -> service.handleWebhook(body, RazorpaySignatures.sign(body, "wrong secret"), "evt_1"))
                .isInstanceOf(BadRequestException.class);
        verify(payments, never()).recordWebhookEvent(anyString(), anyString());
    }

    @Test
    void otherEventsAreAcknowledgedAndIgnored() {
        byte[] body = event("payment.failed", "failed");
        when(payments.recordWebhookEvent(anyString(), anyString())).thenReturn(1);

        service.handleWebhook(body, RazorpaySignatures.sign(body, WEBHOOK_SECRET), "evt_2");

        verify(billing, never()).completePayment(any(), anyLong(), anyString(), any());
    }
}
