package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.ConflictException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Locale;

/**
 * Stripe Checkout over Stripe's REST API (no SDK needed: one form-encoded POST).
 * Used when app.billing.stripe.secret-key is set; "sk_test_..." keys never charge real cards.
 */
@Slf4j
public class StripePaymentGateway implements PaymentGateway {

    private final RestClient restClient;
    private final JsonMapper jsonMapper;
    private final String secretKey;
    private final String frontendUrl;

    public StripePaymentGateway(String apiBaseUrl, String secretKey, String frontendUrl, JsonMapper jsonMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder().baseUrl(apiBaseUrl).requestFactory(requestFactory).build();
        this.jsonMapper = jsonMapper;
        this.secretKey = secretKey;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public Payment.Provider provider() {
        return Payment.Provider.STRIPE;
    }

    @Override
    public boolean testMode() {
        return secretKey.startsWith("sk_test_");
    }

    @Override
    public CheckoutSession createCheckout(Payment payment, User user, PremiumPlan plan) {
        String returnUrl = frontendUrl + "/billing?payment=" + payment.getId() + "&result=";

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "payment");
        form.add("client_reference_id", String.valueOf(payment.getId()));
        form.add("customer_email", user.getEmail());
        form.add("success_url", returnUrl + "success");
        form.add("cancel_url", returnUrl + "cancelled");
        form.add("line_items[0][quantity]", "1");
        form.add("line_items[0][price_data][currency]", plan.currency().toLowerCase(Locale.ROOT));
        form.add("line_items[0][price_data][unit_amount]", String.valueOf(plan.amountMinor()));
        form.add("line_items[0][price_data][product_data][name]", plan.displayName());
        form.add("metadata[payment_id]", String.valueOf(payment.getId()));

        try {
            String body = restClient.post()
                    .uri("/v1/checkout/sessions")
                    .header("Authorization", "Bearer " + secretKey)
                    // If this request is retried (timeout, double click), Stripe returns the session it
                    // already created for this key instead of creating a second one.
                    .header("Idempotency-Key", "smartchat-checkout-" + payment.getId())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);
            JsonNode session = body == null ? null : jsonMapper.readTree(body);
            if (session == null || !session.hasNonNull("id") || !session.hasNonNull("url")) {
                throw new IllegalStateException("Stripe returned no checkout session");
            }
            return new CheckoutSession(session.path("id").asString(), session.path("url").asString());
        } catch (RestClientException | JacksonException | IllegalStateException e) {
            log.error("Creating a Stripe checkout session for payment {} failed", payment.getId(), e);
            throw new ConflictException("The payment page couldn't be opened. Please try again in a moment.");
        }
    }
}
