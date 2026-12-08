package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.billing.BillingOverviewResponse;
import com.smartchat.smartchat.dto.billing.CheckoutResponse;
import com.smartchat.smartchat.dto.billing.RazorpayCheckoutResponse;
import com.smartchat.smartchat.dto.billing.PaymentResponse;
import com.smartchat.smartchat.dto.billing.PlanResponse;
import com.smartchat.smartchat.dto.billing.SimulatedCheckoutRequest.Outcome;
import com.smartchat.smartchat.entity.Notification;
import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.Payment.PaymentStatus;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.repository.PaymentRepository;
import com.smartchat.smartchat.repository.UserRepository;
import com.smartchat.smartchat.service.UserService;
import com.smartchat.smartchat.service.chat.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Premium purchases.
 *
 * <ol>
 *   <li>{@link #startCheckout} records a PENDING payment and asks the gateway for a hosted payment page.</li>
 *   <li>The user pays there. Returning to the app proves nothing: anyone can open the success URL.</li>
 *   <li>The provider calls {@link #handleWebhook} with a signed event. Only that marks the payment
 *       COMPLETED and extends Premium. It is idempotent, because providers redeliver events.</li>
 * </ol>
 * Razorpay works a little differently: its checkout opens inside the app and hands back a signed
 * payment id, which {@link RazorpayPayments} verifies with Razorpay before completing the payment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BillingService {

    /** Marks a payment whose provider checkout hasn't been created yet (the column is NOT NULL). */
    private static final String PLACEHOLDER_SESSION_PREFIX = "pending_";
    /** A checkout started this recently and not finished is reused instead of creating another. */
    private static final Duration REUSE_PENDING_FOR = Duration.ofMinutes(30);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final PaymentGateway gateway;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final UserService userService;
    private final NotificationService notificationService;
    private final AppProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public BillingOverviewResponse overview(String email) {
        User user = userService.getByEmail(email);
        List<PlanResponse> plans = Arrays.stream(PremiumPlan.values()).map(this::toPlan).toList();
        return new BillingOverviewResponse(gateway.provider().name(), gateway.testMode(),
                user.isPremium(now()), user.getPremiumUntil(), plans);
    }

    @Transactional
    public CheckoutResponse startCheckout(String planCode, String email) {
        PremiumPlan plan = PremiumPlan.fromCode(planCode);
        User user = userService.getByEmail(email);

        var recent = paymentRepository.findFirstByUser_IdAndPlanAndStatusAndCreatedAtAfterOrderByIdDesc(
                user.getId(), plan.name(), PaymentStatus.PENDING, now().minus(REUSE_PENDING_FOR));
        if (recent.isPresent() && recent.get().getProvider() == gateway.provider()
                && !recent.get().getCheckoutSessionId().startsWith(PLACEHOLDER_SESSION_PREFIX)) {
            return checkoutResponse(recent.get(), user);
        }

        // Saved first so the gateway can use our payment id (Stripe: client_reference_id and the
        // idempotency key). The session id column is NOT NULL, so it holds a placeholder until then.
        Payment payment = paymentRepository.saveAndFlush(Payment.builder()
                .user(user)
                .provider(gateway.provider())
                .plan(plan.name())
                .amountMinor(plan.amountMinor())
                .currency(plan.currency())
                .checkoutSessionId(PLACEHOLDER_SESSION_PREFIX + UUID.randomUUID())
                .status(PaymentStatus.PENDING)
                .build());

        CheckoutSession session = gateway.createCheckout(payment, user, plan);
        payment.setCheckoutSessionId(session.id());
        payment.setCheckoutUrl(session.url());
        return checkoutResponse(payment, user);
    }

    /** A hosted page to go to, or (Razorpay) the options to open its checkout inside the app. */
    private CheckoutResponse checkoutResponse(Payment payment, User user) {
        RazorpayCheckoutResponse razorpay = null;
        if (payment.getProvider() == Payment.Provider.RAZORPAY) {
            razorpay = new RazorpayCheckoutResponse(properties.billing().razorpay().keyId(), payment.getCheckoutSessionId(),
                    payment.getAmountMinor(), payment.getCurrency(), "SmartChat",
                    PremiumPlan.fromCode(payment.getPlan()).displayName(), user.getUsername(), user.getEmail());
        }
        return new CheckoutResponse(payment.getId(), payment.getCheckoutUrl(), razorpay);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> history(String email) {
        User user = userService.getByEmail(email);
        return paymentRepository.findTop50ByUser_IdOrderByCreatedAtDescIdDesc(user.getId()).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public PaymentResponse payment(Long paymentId, String email) {
        return toResponse(ownPayment(paymentRepository.findById(paymentId), email));
    }

    /** For the simulated checkout page: what is being paid for. */
    @Transactional(readOnly = true)
    public PaymentResponse checkoutSession(String sessionId, String email) {
        return toResponse(ownPayment(paymentRepository.findByCheckoutSessionId(sessionId), email));
    }

    /**
     * The simulated checkout's "Pay" / "Cancel" buttons. Like Stripe, the result is delivered as a
     * signed webhook event, and it goes through exactly the same {@link #handleWebhook} code.
     */
    @Transactional
    public PaymentResponse completeSimulatedCheckout(String sessionId, Outcome outcome, String email) {
        if (gateway.provider() != Payment.Provider.SIMULATED) {
            throw new ResourceNotFoundException("Not found");
        }
        Payment payment = ownPayment(paymentRepository.findByCheckoutSessionId(sessionId), email);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new BadRequestException("This checkout is already finished.");
        }

        byte[] event = simulatedEvent(payment, outcome);
        long timestamp = clock.instant().getEpochSecond();
        handleWebhook(event, WebhookSignature.header(event, properties.billing().webhookSecret(), timestamp));
        return toResponse(paymentRepository.findById(payment.getId()).orElseThrow());
    }

    /**
     * Handles a payment provider event. The raw bytes are verified before anything is parsed.
     * Unknown event types and unknown sessions are acknowledged and ignored, so the provider
     * doesn't keep retrying them.
     */
    @Transactional
    public void handleWebhook(byte[] payload, String signatureHeader) {
        WebhookSignature.verify(payload, signatureHeader, properties.billing().webhookSecret(),
                clock.instant().getEpochSecond(), WebhookSignature.DEFAULT_TOLERANCE_SECONDS);

        JsonNode event;
        try {
            event = jsonMapper.readTree(new String(payload, StandardCharsets.UTF_8));
        } catch (JacksonException e) {
            throw new BadRequestException("Invalid webhook payload.");
        }
        String eventId = event.path("id").asString("");
        String type = event.path("type").asString("");
        if (eventId.isBlank() || type.isBlank()) {
            throw new BadRequestException("Invalid webhook payload.");
        }

        // At-least-once delivery: the first copy inserts the id, every repeat is skipped here.
        if (paymentRepository.recordWebhookEvent(eventId, type) == 0) {
            log.info("Webhook event {} ({}) was already processed", eventId, type);
            return;
        }

        JsonNode session = event.path("data").path("object");
        switch (type) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> {
                // "unpaid" means a delayed method (e.g. bank transfer); async_payment_succeeded follows.
                if ("paid".equals(session.path("payment_status").asString(""))) {
                    complete(session);
                }
            }
            case "checkout.session.expired" -> finishUnpaid(session, PaymentStatus.EXPIRED);
            case "checkout.session.async_payment_failed" -> finishUnpaid(session, PaymentStatus.FAILED);
            default -> log.debug("Ignoring webhook event type {}", type);
        }
    }

    /** Hourly: Premium that ran out goes back to FREE in the stored tier (reads already check the date). */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    @Transactional
    public void downgradeExpiredPremium() {
        int downgraded = userRepository.downgradeExpiredPremium(now());
        if (downgraded > 0) {
            log.info("Premium expired for {} users", downgraded);
        }
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    private void complete(JsonNode session) {
        Payment payment = paymentRepository.findForUpdateByCheckoutSessionId(session.path("id").asString("")).orElse(null);
        if (payment == null) {
            log.warn("Payment webhook for unknown checkout session {}", session.path("id").asString(""));
            return;
        }
        completePayment(payment, session.path("amount_total").asLong(-1), session.path("currency").asString(""), null);
    }

    /**
     * Marks a payment (locked by the caller) as paid and extends the user's Premium. Every
     * provider ends up here. Does nothing if it's already completed (providers report a payment
     * more than once), and fails the payment if the amount charged isn't what was ordered.
     *
     * @param amount   what the provider says was charged, in minor units, from its own records
     * @param providerPaymentId the provider's payment id, if it has one separate from the session
     */
    public void completePayment(Payment payment, long amount, String currency, String providerPaymentId) {
        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            return; // e.g. "completed" and "async_payment_succeeded" for the same session
        }

        // The amount comes from the provider's own record of what was charged; it must match the order.
        if (amount != payment.getAmountMinor() || !currency.equalsIgnoreCase(payment.getCurrency())) {
            log.error("Payment {} amount mismatch: expected {} {}, got {} {}", payment.getId(),
                    payment.getAmountMinor(), payment.getCurrency(), amount, currency);
            payment.setStatus(PaymentStatus.FAILED);
            return;
        }

        PremiumPlan plan = PremiumPlan.fromCode(payment.getPlan());
        User user = userRepository.findForUpdateById(payment.getUser().getId()).orElseThrow();
        LocalDateTime now = now();
        // Buying while still Premium adds the days on top instead of losing what's left.
        LocalDateTime from = user.isPremium(now) ? user.getPremiumUntil() : now;
        LocalDateTime until = from.plusDays(plan.durationDays());

        user.setTier(User.UserTier.PREMIUM);
        user.setPremiumUntil(until);
        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setProviderPaymentId(providerPaymentId);
        payment.setPaidAt(now);
        payment.setPremiumFrom(from);
        payment.setPremiumUntil(until);

        notificationService.notify(user, Notification.NotificationType.PAYMENT_SUCCEEDED,
                "Payment received. Premium is active until " + until.format(DATE) + ".", payment.getId());
        log.info("Payment {} completed; user {} is Premium until {}", payment.getId(), user.getId(), until);
    }

    private void finishUnpaid(JsonNode session, PaymentStatus status) {
        paymentRepository.findForUpdateByCheckoutSessionId(session.path("id").asString(""))
                .filter(payment -> payment.getStatus() == PaymentStatus.PENDING)
                .ifPresent(payment -> payment.setStatus(status));
    }

    /** A Stripe-shaped event, so the webhook handler can't tell it apart from Stripe's own. */
    private byte[] simulatedEvent(Payment payment, Outcome outcome) {
        ObjectNode event = jsonMapper.createObjectNode();
        event.put("id", "evt_sim_" + UUID.randomUUID().toString().replace("-", ""));
        event.put("object", "event");
        event.put("type", outcome == Outcome.PAY ? "checkout.session.completed" : "checkout.session.expired");
        event.put("created", clock.instant().getEpochSecond());
        event.put("livemode", false);

        ObjectNode session = event.putObject("data").putObject("object");
        session.put("id", payment.getCheckoutSessionId());
        session.put("object", "checkout.session");
        session.put("client_reference_id", String.valueOf(payment.getId()));
        session.put("amount_total", payment.getAmountMinor());
        session.put("currency", payment.getCurrency().toLowerCase(Locale.ROOT));
        session.put("payment_status", outcome == Outcome.PAY ? "paid" : "unpaid");
        session.put("status", outcome == Outcome.PAY ? "complete" : "expired");

        return jsonMapper.writeValueAsString(event).getBytes(StandardCharsets.UTF_8);
    }

    /** Another user's payment looks exactly like a missing one. */
    private Payment ownPayment(java.util.Optional<Payment> payment, String email) {
        User user = userService.getByEmail(email);
        return payment.filter(p -> p.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
    }

    private PlanResponse toPlan(PremiumPlan plan) {
        AppProperties.Files files = properties.files();
        return new PlanResponse(plan.name(), plan.displayName(), plan.amountMinor(), plan.currency(),
                plan.durationDays(), List.of(
                        "Send files up to " + mb(files.premiumMaxUploadSize().toBytes()) + " (Free: "
                                + mb(files.freeMaxUploadSize().toBytes()) + ")",
                        "Ask SmartBot " + properties.assistant().premiumDailyMessages() + " questions a day (Free: "
                                + properties.assistant().freeDailyMessages() + ")",
                        "Premium badge next to your name in every chat",
                        "Buy again any time to add another " + plan.durationDays() + " days"));
    }

    public PaymentResponse toResponse(Payment payment) {
        String planName = Arrays.stream(PremiumPlan.values())
                .filter(plan -> plan.name().equals(payment.getPlan()))
                .map(PremiumPlan::displayName)
                .findFirst()
                .orElse(payment.getPlan());
        return new PaymentResponse(payment.getId(), payment.getPlan(), planName, payment.getAmountMinor(),
                payment.getCurrency(), payment.getStatus().name(), payment.getProvider().name(),
                payment.getCheckoutSessionId(), payment.getCreatedAt(), payment.getPaidAt(),
                payment.getPremiumFrom(), payment.getPremiumUntil());
    }

    private static String mb(long bytes) {
        long mb = bytes / (1024 * 1024);
        return mb >= 1 ? mb + " MB" : (bytes / 1024) + " KB";
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
