package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.dto.billing.PaymentResponse;
import com.smartchat.smartchat.dto.billing.RazorpayVerifyRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Razorpay's side of billing (404 when Razorpay isn't configured). */
@RestController
@RequestMapping("/api/billing/razorpay")
@RequiredArgsConstructor
public class RazorpayController {

    private final RazorpayPayments razorpayPayments;

    /** After checkout.js reports success: verify it and complete the payment. */
    @PostMapping("/verify")
    public PaymentResponse verify(@Valid @RequestBody RazorpayVerifyRequest request,
                                  @AuthenticationPrincipal UserDetails user) {
        return razorpayPayments.verify(request, user.getUsername());
    }

    /** Called by Razorpay (no JWT; the signature authenticates it). Raw bytes: the signature covers them. */
    @PostMapping("/webhook")
    public ResponseEntity<Void> webhook(@RequestBody byte[] payload,
                                        @RequestHeader(name = "X-Razorpay-Signature", required = false) String signature,
                                        @RequestHeader(name = "X-Razorpay-Event-Id", required = false) String eventId) {
        razorpayPayments.handleWebhook(payload, signature, eventId);
        return ResponseEntity.ok().build();
    }
}
