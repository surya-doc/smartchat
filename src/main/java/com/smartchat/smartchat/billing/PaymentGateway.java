package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;

/**
 * Starts a hosted checkout. The result of the payment never comes back through this interface:
 * the provider reports it later with a signed webhook, which is the only thing that completes a
 * payment (see BillingService#handleWebhook).
 */
public interface PaymentGateway {

    Payment.Provider provider();

    /** True when no real money can move (Stripe test keys, or the simulated checkout). */
    boolean testMode();

    CheckoutSession createCheckout(Payment payment, User user, PremiumPlan plan);
}
