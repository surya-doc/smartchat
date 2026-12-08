package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * The three Razorpay REST calls the app needs (no SDK): create an order, read a payment, and
 * capture it. Authenticated with HTTP Basic (key id : key secret).
 */
public class RazorpayClient {

    private final RestClient restClient;
    private final JsonMapper jsonMapper;
    private final String authorization;

    public RazorpayClient(AppProperties.Billing.Razorpay settings, JsonMapper jsonMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder().baseUrl(settings.apiBaseUrl()).requestFactory(requestFactory).build();
        this.jsonMapper = jsonMapper;
        this.authorization = "Basic " + Base64.getEncoder().encodeToString(
                (settings.keyId() + ":" + settings.keySecret()).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Creates an order for {@code amountMinor} (paise). Checkout can only pay an order created
     * here, so the amount can't be changed in the browser.
     *
     * @return the order id ("order_...")
     */
    public String createOrder(long amountMinor, String currency, String receipt, Map<String, String> notes) {
        ObjectNode body = jsonMapper.createObjectNode();
        body.put("amount", amountMinor);
        body.put("currency", currency);
        body.put("receipt", receipt.length() > 40 ? receipt.substring(0, 40) : receipt);
        ObjectNode notesNode = body.putObject("notes");
        notes.forEach(notesNode::put);
        JsonNode order = call(restClient.post().uri("/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonMapper.writeValueAsString(body)), "create an order");
        String id = order.path("id").asString("");
        if (id.isBlank()) {
            throw new RazorpayException("Razorpay returned no order id");
        }
        return id;
    }

    public RazorpayPayment fetchPayment(String paymentId) {
        return RazorpayPayment.from(call(restClient.get().uri("/v1/payments/{id}", paymentId), "read payment " + paymentId));
    }

    /** Takes the money for an authorized payment (needed when the account doesn't capture automatically). */
    public RazorpayPayment capture(String paymentId, long amountMinor, String currency) {
        ObjectNode body = jsonMapper.createObjectNode();
        body.put("amount", amountMinor);
        body.put("currency", currency);
        return RazorpayPayment.from(call(restClient.post().uri("/v1/payments/{id}/capture", paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonMapper.writeValueAsString(body)), "capture payment " + paymentId));
    }

    private JsonNode call(RestClient.RequestHeadersSpec<?> request, String what) {
        try {
            String body = request.header("Authorization", authorization).retrieve().body(String.class);
            return jsonMapper.readTree(body == null ? "{}" : body);
        } catch (RestClientResponseException e) {
            throw new RazorpayException("Razorpay refused to " + what + ": HTTP " + e.getStatusCode().value()
                    + " " + e.getResponseBodyAsString(), e);
        } catch (RestClientException | JacksonException e) {
            throw new RazorpayException("Couldn't " + what + " with Razorpay: " + e.getMessage(), e);
        }
    }

    /**
     * Razorpay's record of a payment.
     *
     * @param status created, authorized, captured, refunded or failed
     * @param amount in paise
     */
    public record RazorpayPayment(String id, String orderId, String status, long amount, String currency) {

        static RazorpayPayment from(JsonNode payment) {
            return new RazorpayPayment(payment.path("id").asString(""), payment.path("order_id").asString(""),
                    payment.path("status").asString(""), payment.path("amount").asLong(-1),
                    payment.path("currency").asString(""));
        }

        public boolean captured() {
            return "captured".equals(status);
        }
    }

    /** A Razorpay call failed; the message is for the logs, not for users. */
    public static class RazorpayException extends RuntimeException {

        public RazorpayException(String message) {
            super(message);
        }

        public RazorpayException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
