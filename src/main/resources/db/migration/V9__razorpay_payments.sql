-- Razorpay as a third payment provider (test mode needs no KYC, so it works for a demo in India).
-- A Razorpay order id ("order_...") goes in checkout_session_id like a Stripe session id; the id of
-- the payment that paid it ("pay_...") is kept for reconciliation and refunds.

ALTER TABLE payments
    MODIFY COLUMN provider ENUM('SIMULATED','STRIPE','RAZORPAY') NOT NULL DEFAULT 'SIMULATED',
    ADD COLUMN provider_payment_id VARCHAR(100) NULL AFTER checkout_session_id;
