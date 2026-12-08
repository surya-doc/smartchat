package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.billing.WebhookSignature;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payments use the simulated checkout here (no Stripe key in the test profile). */
class BillingApiTests extends IntegrationTestBase {

    private static final String WEBHOOK_SECRET = "whsec_test_only_webhook_secret_0123456789"; // application-test.yml

    @Autowired
    private UserRepository userRepository;

    @Test
    void overviewShowsThePlanAndTestMode() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(get("/api/billing").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("SIMULATED"))
                .andExpect(jsonPath("$.testMode").value(true))
                .andExpect(jsonPath("$.premium").value(false))
                .andExpect(jsonPath("$.plans[0].code").value("PREMIUM_MONTH"))
                .andExpect(jsonPath("$.plans[0].amountMinor").value(19900))
                .andExpect(jsonPath("$.plans[0].currency").value("INR"));
    }

    @Test
    void payingMakesTheUserPremium() throws Exception {
        TestUser user = registerUser();
        Checkout checkout = startCheckout(user);

        mockMvc.perform(get("/api/billing/checkout/{session}", checkout.sessionId()).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amountMinor").value(19900));

        mockMvc.perform(simulate(user, checkout.sessionId(), "PAY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.premiumUntil").exists());

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(jsonPath("$.tier").value("PREMIUM"))
                .andExpect(jsonPath("$.uploadLimitBytes").value(2 * 1024 * 1024)); // Premium limit in tests

        mockMvc.perform(get("/api/billing/payments").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].planName").value(containsString("Premium")));

        // A file over the free limit (1 MB) but under the Premium one (2 MB) can now be sent.
        byte[] file = new byte[1536 * 1024];
        byte[] pdf = "%PDF-1.7".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(pdf, 0, file, 0, pdf.length);
        mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "big.pdf", "application/pdf", file))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isCreated());

        // Messages carry the Premium badge.
        long roomId = createRoom(user, "premium-" + user.username(), false);
        mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"hi\"}"))
                .andExpect(jsonPath("$.senderPremium").value(true));
    }

    @Test
    void aDoubleClickReusesTheSameCheckout() throws Exception {
        TestUser user = registerUser();
        assertThat(startCheckout(user).paymentId()).isEqualTo(startCheckout(user).paymentId());
    }

    @Test
    void aRedeliveredWebhookDoesNotAddPremiumTwice() throws Exception {
        TestUser user = registerUser();
        Checkout checkout = startCheckout(user);
        byte[] event = completedEvent("evt_" + UUID.randomUUID(), checkout.sessionId(), 19900, "inr");

        mockMvc.perform(webhook(event)).andExpect(status().isOk());
        LocalDateTime premiumUntil = user(user).getPremiumUntil();
        assertThat(premiumUntil).isCloseTo(LocalDateTime.now().plusDays(30), within(5, ChronoUnit.MINUTES));

        // Same event again (providers deliver at least once), then a different event for the same payment.
        mockMvc.perform(webhook(event)).andExpect(status().isOk());
        mockMvc.perform(webhook(completedEvent("evt_" + UUID.randomUUID(), checkout.sessionId(), 19900, "inr")))
                .andExpect(status().isOk());

        assertThat(user(user).getPremiumUntil()).isEqualTo(premiumUntil);
    }

    @Test
    void buyingAgainAddsTheDaysOnTop() throws Exception {
        TestUser user = registerUser();
        mockMvc.perform(simulate(user, startCheckout(user).sessionId(), "PAY")).andExpect(status().isOk());
        mockMvc.perform(simulate(user, startCheckout(user).sessionId(), "PAY")).andExpect(status().isOk());

        assertThat(user(user).getPremiumUntil()).isCloseTo(LocalDateTime.now().plusDays(60), within(5, ChronoUnit.MINUTES));
    }

    @Test
    void forgedWebhooksAreRejected() throws Exception {
        TestUser user = registerUser();
        Checkout checkout = startCheckout(user);
        byte[] event = completedEvent("evt_" + UUID.randomUUID(), checkout.sessionId(), 19900, "inr");

        long now = Instant.now().getEpochSecond();
        mockMvc.perform(post("/api/billing/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(WebhookSignature.HEADER, WebhookSignature.header(event, "whsec_attacker_guess", now))
                        .content(event))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/billing/webhook").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isBadRequest());

        assertThat(user(user).isPremium(LocalDateTime.now())).isFalse();
    }

    @Test
    void aPaymentForTheWrongAmountDoesNotGrantPremium() throws Exception {
        TestUser user = registerUser();
        Checkout checkout = startCheckout(user);

        mockMvc.perform(webhook(completedEvent("evt_" + UUID.randomUUID(), checkout.sessionId(), 100, "inr")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/billing/payments/{id}", checkout.paymentId()).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(jsonPath("$.status").value("FAILED"));
        assertThat(user(user).isPremium(LocalDateTime.now())).isFalse();
    }

    @Test
    void cancellingExpiresTheCheckout() throws Exception {
        TestUser user = registerUser();
        Checkout checkout = startCheckout(user);

        mockMvc.perform(simulate(user, checkout.sessionId(), "CANCEL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        mockMvc.perform(simulate(user, checkout.sessionId(), "PAY"))
                .andExpect(status().isBadRequest());
        assertThat(user(user).isPremium(LocalDateTime.now())).isFalse();
    }

    @Test
    void nobodyElseCanSeeOrPayMyCheckout() throws Exception {
        TestUser owner = registerUser();
        TestUser other = registerUser();
        Checkout checkout = startCheckout(owner);

        mockMvc.perform(get("/api/billing/checkout/{session}", checkout.sessionId()).header(HttpHeaders.AUTHORIZATION, other.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/billing/payments/{id}", checkout.paymentId()).header(HttpHeaders.AUTHORIZATION, other.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(simulate(other, checkout.sessionId(), "PAY"))
                .andExpect(status().isNotFound());
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    private Checkout startCheckout(TestUser user) throws Exception {
        String json = mockMvc.perform(post("/api/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\": \"PREMIUM_MONTH\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(json, "$.checkoutUrl");
        assertThat(url).startsWith("http://localhost:4200/billing/checkout/cs_test_sim_");
        return new Checkout(((Number) JsonPath.read(json, "$.paymentId")).longValue(), url.substring(url.lastIndexOf('/') + 1));
    }

    private static MockHttpServletRequestBuilder simulate(TestUser user, String sessionId, String outcome) {
        return post("/api/billing/checkout/{session}/simulate", sessionId)
                .header(HttpHeaders.AUTHORIZATION, user.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"%s\"}".formatted(outcome));
    }

    /** A webhook call exactly as Stripe would send it: raw JSON body + Stripe-Signature header. */
    private static MockHttpServletRequestBuilder webhook(byte[] event) {
        return post("/api/billing/webhook")
                .contentType(MediaType.APPLICATION_JSON)
                .header(WebhookSignature.HEADER, WebhookSignature.header(event, WEBHOOK_SECRET, Instant.now().getEpochSecond()))
                .content(event);
    }

    private static byte[] completedEvent(String eventId, String sessionId, long amount, String currency) {
        return """
                {"id": "%s", "object": "event", "type": "checkout.session.completed",
                 "data": {"object": {"id": "%s", "object": "checkout.session", "payment_status": "paid",
                                     "amount_total": %d, "currency": "%s"}}}
                """.formatted(eventId, sessionId, amount, currency).getBytes(StandardCharsets.UTF_8);
    }

    private User user(TestUser user) {
        return userRepository.findByEmail(user.email()).orElseThrow();
    }

    private record Checkout(long paymentId, String sessionId) {
    }

    @Test
    void razorpayEndpointsAreOffWithoutRazorpayKeys() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(post("/api/billing/razorpay/verify")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentId\": 1, \"razorpayPaymentId\": \"pay_x\", \"razorpaySignature\": \"abc\"}"))
                .andExpect(status().isNotFound());
        // The webhook needs no JWT (Razorpay signs it instead), so this is a 404, not a 401.
        mockMvc.perform(post("/api/billing/razorpay/webhook")
                        .header("X-Razorpay-Signature", "abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void theSimulatedCheckoutHasNoRazorpayOptions() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(post("/api/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\": \"PREMIUM_MONTH\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.checkoutUrl").isNotEmpty())
                .andExpect(jsonPath("$.razorpay").doesNotExist());
    }
}
