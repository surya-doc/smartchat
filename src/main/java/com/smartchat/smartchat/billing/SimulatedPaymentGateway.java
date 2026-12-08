package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;

import java.util.UUID;

/**
 * Checkout without a payment provider account, for development and demos. The "hosted page" is
 * the app's own /billing/checkout/{sessionId} screen; paying there makes the server sign a
 * Stripe-format webhook event and run it through the same verification and handling as a real one.
 * No card details are ever asked for and no money moves.
 */
public class SimulatedPaymentGateway implements PaymentGateway {

    private final String frontendUrl;

    public SimulatedPaymentGateway(String frontendUrl) {
        this.frontendUrl = frontendUrl;
    }

    @Override
    public Payment.Provider provider() {
        return Payment.Provider.SIMULATED;
    }

    @Override
    public boolean testMode() {
        return true;
    }

    @Override
    public CheckoutSession createCheckout(Payment payment, User user, PremiumPlan plan) {
        String sessionId = "cs_test_sim_" + UUID.randomUUID().toString().replace("-", "");
        return new CheckoutSession(sessionId, frontendUrl + "/billing/checkout/" + sessionId);
    }
}
