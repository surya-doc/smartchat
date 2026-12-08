package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.entity.Payment;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.ConflictException;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * Razorpay Checkout. There's no hosted page to redirect to: the app creates an order here, then
 * opens Razorpay's checkout (checkout.js) for that order inside the app. See RazorpayPayments for
 * how the result is verified.
 */
@Slf4j
public class RazorpayPaymentGateway implements PaymentGateway {

    private final RazorpayClient client;
    private final boolean testMode;

    public RazorpayPaymentGateway(RazorpayClient client, boolean testMode) {
        this.client = client;
        this.testMode = testMode;
    }

    @Override
    public Payment.Provider provider() {
        return Payment.Provider.RAZORPAY;
    }

    @Override
    public boolean testMode() {
        return testMode;
    }

    /** The "session" is a Razorpay order; there's no URL. */
    @Override
    public CheckoutSession createCheckout(Payment payment, User user, PremiumPlan plan) {
        try {
            String orderId = client.createOrder(plan.amountMinor(), plan.currency(), "smartchat-" + payment.getId(),
                    Map.of("payment_id", String.valueOf(payment.getId()), "plan", plan.name()));
            return new CheckoutSession(orderId, null);
        } catch (RazorpayClient.RazorpayException e) {
            log.error("Creating a Razorpay order for payment {} failed: {}", payment.getId(), e.getMessage());
            throw new ConflictException("The payment page couldn't be opened. Please try again in a moment.");
        }
    }
}
