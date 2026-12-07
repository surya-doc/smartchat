package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.dto.billing.BillingOverviewResponse;
import com.smartchat.smartchat.dto.billing.CheckoutRequest;
import com.smartchat.smartchat.dto.billing.CheckoutResponse;
import com.smartchat.smartchat.dto.billing.PaymentResponse;
import com.smartchat.smartchat.dto.billing.SimulatedCheckoutRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/billing")
@RequiredArgsConstructor
public class BillingController {

    private final BillingService billingService;

    /** Plans, the user's Premium status and whether payments are in test mode. */
    @GetMapping
    public BillingOverviewResponse overview(@AuthenticationPrincipal UserDetails user) {
        return billingService.overview(user.getUsername());
    }

    /** Starts a checkout; the client then sends the user to {@code checkoutUrl}. */
    @PostMapping("/checkout")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckoutResponse checkout(@Valid @RequestBody CheckoutRequest request,
                                     @AuthenticationPrincipal UserDetails user) {
        return billingService.startCheckout(request.plan(), user.getUsername());
    }

    /** The user's transaction history, newest first. */
    @GetMapping("/payments")
    public List<PaymentResponse> history(@AuthenticationPrincipal UserDetails user) {
        return billingService.history(user.getUsername());
    }

    /** Polled by the app after returning from checkout, until the webhook has completed the payment. */
    @GetMapping("/payments/{paymentId:\\d+}")
    public PaymentResponse payment(@PathVariable Long paymentId, @AuthenticationPrincipal UserDetails user) {
        return billingService.payment(paymentId, user.getUsername());
    }

    @GetMapping("/checkout/{sessionId}")
    public PaymentResponse checkoutSession(@PathVariable String sessionId, @AuthenticationPrincipal UserDetails user) {
        return billingService.checkoutSession(sessionId, user.getUsername());
    }

    /** The simulated checkout page's Pay / Cancel buttons (404 when real Stripe is configured). */
    @PostMapping("/checkout/{sessionId}/simulate")
    public PaymentResponse simulate(@PathVariable String sessionId,
                                    @Valid @RequestBody SimulatedCheckoutRequest request,
                                    @AuthenticationPrincipal UserDetails user) {
        return billingService.completeSimulatedCheckout(sessionId, request.outcome(), user.getUsername());
    }

    /**
     * Called by the payment provider, not by users (no JWT; the signature authenticates it).
     * The body is taken as raw bytes: the signature covers the exact bytes sent, and parsing and
     * re-serializing the JSON first would change them.
     */
    @PostMapping("/webhook")
    public ResponseEntity<Void> webhook(@RequestBody byte[] payload,
                                        @RequestHeader(name = WebhookSignature.HEADER, required = false) String signature) {
        billingService.handleWebhook(payload, signature);
        return ResponseEntity.ok().build();
    }
}
