package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.billing.PaymentResponse;
import com.smartchat.smartchat.dto.billing.RazorpayVerifyRequest;
import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ConflictException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.repository.PaymentRepository;
import com.smartchat.smartchat.service.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * Confirms Razorpay payments. Two independent paths lead to {@link BillingService#completePayment},
 * and whichever comes first wins (the payment row is locked, and completing twice does nothing):
 * <ol>
 *   <li>{@link #verify}: right after paying, the app sends back what checkout.js returned. The
 *       signature proves it came from Razorpay; the payment is then read from Razorpay's API
 *       (and captured if needed), so the amount and status come from Razorpay, not the browser.</li>
 *   <li>{@link #handleWebhook}: Razorpay's signed {@code payment.captured} / {@code order.paid}
 *       events, for when the browser closes before step 1. Needs a URL Razorpay can reach, so it
 *       only applies once deployed.</li>
 * </ol>
 */
@Slf4j
@Service
public class RazorpayPayments {

    private static final String NOT_VERIFIED = "The payment couldn't be verified.";

    private final PaymentRepository paymentRepository;
    private final BillingService billingService;
    private final UserService userService;
    private final JsonMapper jsonMapper;
    private final AppProperties.Billing.Razorpay settings;
    /** Null when Razorpay isn't configured; then both endpoints answer 404. */
    private final RazorpayClient client;

    public RazorpayPayments(PaymentRepository paymentRepository, BillingService billingService, UserService userService,
                            AppProperties properties, JsonMapper jsonMapper) {
        this.paymentRepository = paymentRepository;
        this.billingService = billingService;
        this.userService = userService;
        this.jsonMapper = jsonMapper;
        this.settings = properties.billing().razorpay();
        this.client = settings != null && settings.enabled() ? new RazorpayClient(settings, jsonMapper) : null;
    }

    @Transactional
    public PaymentResponse verify(RazorpayVerifyRequest request, String email) {
        if (client == null) {
            throw new ResourceNotFoundException("Not found");
        }
        User user = userService.getByEmail(email);
        // Locked: Razorpay's webhook may be completing this same payment right now.
        Payment payment = paymentRepository.findForUpdateById(request.paymentId())
                .filter(p -> p.getUser().getId().equals(user.getId()) && p.getProvider() == Payment.Provider.RAZORPAY)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        if (!RazorpaySignatures.paymentSignatureValid(payment.getCheckoutSessionId(), request.razorpayPaymentId(),
                request.razorpaySignature(), settings.keySecret())) {
            log.warn("Razorpay signature mismatch for payment {}", payment.getId());
            throw new BadRequestException(NOT_VERIFIED);
        }
        if (payment.getStatus() != Payment.PaymentStatus.COMPLETED) {
            settle(payment, request.razorpayPaymentId());
        }
        return billingService.toResponse(payment);
    }

    /** Reads the payment from Razorpay, captures it if it's only authorized, then completes ours. */
    private void settle(Payment payment, String razorpayPaymentId) {
        RazorpayClient.RazorpayPayment remote;
        try {
            remote = client.fetchPayment(razorpayPaymentId);
            if (!payment.getCheckoutSessionId().equals(remote.orderId())) {
                log.warn("Razorpay payment {} belongs to order {}, not {}", razorpayPaymentId, remote.orderId(),
                        payment.getCheckoutSessionId());
                throw new BadRequestException(NOT_VERIFIED);
            }
            if ("authorized".equals(remote.status())) {
                // Accounts set to manual capture stop here; capturing is what actually takes the money.
                remote = client.capture(remote.id(), payment.getAmountMinor(), payment.getCurrency());
            }
        } catch (RazorpayClient.RazorpayException e) {
            log.error("Confirming payment {} with Razorpay failed: {}", payment.getId(), e.getMessage());
            throw new ConflictException("We couldn't confirm the payment with Razorpay yet. It will show up here once it's confirmed.");
        }
        if (!remote.captured()) {
            throw new ConflictException("The payment hasn't gone through yet.");
        }
        billingService.completePayment(payment, remote.amount(), remote.currency(), remote.id());
    }

    /**
     * Razorpay's webhook. Unknown events and orders are acknowledged and ignored so Razorpay
     * doesn't keep retrying them; a redelivered event is skipped.
     */
    @Transactional
    public void handleWebhook(byte[] body, String signature, String eventIdHeader) {
        if (client == null || !StringUtils.hasText(settings.webhookSecret())) {
            throw new ResourceNotFoundException("Not found");
        }
        if (!RazorpaySignatures.webhookSignatureValid(body, signature, settings.webhookSecret())) {
            throw new BadRequestException("Invalid webhook signature.");
        }
        JsonNode event;
        try {
            event = jsonMapper.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (JacksonException e) {
            throw new BadRequestException("Invalid webhook payload.");
        }
        String type = event.path("event").asString("");
        JsonNode remote = event.path("payload").path("payment").path("entity");
        String eventId = StringUtils.hasText(eventIdHeader) ? eventIdHeader : type + ":" + remote.path("id").asString("");

        if (paymentRepository.recordWebhookEvent("razorpay:" + eventId, type) == 0) {
            log.info("Razorpay event {} ({}) was already processed", eventId, type);
            return;
        }
        if (!"payment.captured".equals(type) && !"order.paid".equals(type)) {
            log.debug("Ignoring Razorpay event {}", type);
            return;
        }
        if (!"captured".equals(remote.path("status").asString(""))) {
            return;
        }

        String orderId = remote.path("order_id").asString("");
        Payment payment = paymentRepository.findForUpdateByCheckoutSessionId(orderId).orElse(null);
        if (payment == null || payment.getProvider() != Payment.Provider.RAZORPAY) {
            log.warn("Razorpay event {} for unknown order {}", eventId, orderId);
            return;
        }
        billingService.completePayment(payment, remote.path("amount").asLong(-1), remote.path("currency").asString(""),
                remote.path("id").asString(""));
    }
}
