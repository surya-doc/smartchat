package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/** Picks the payment provider: Stripe when a secret key is configured, otherwise the simulated checkout. */
@Configuration(proxyBeanMethods = false)
public class BillingConfig {

    @Bean
    public PaymentGateway paymentGateway(AppProperties properties, JsonMapper jsonMapper) {
        AppProperties.Billing billing = properties.billing();
        if (billing.webhookSecret() == null || billing.webhookSecret().getBytes(StandardCharsets.UTF_8).length < 16) {
            throw new IllegalStateException("app.billing.webhook-secret must be set (at least 16 bytes)");
        }
        AppProperties.Billing.Stripe stripe = billing.stripe();
        return stripe != null && stripe.enabled()
                ? new StripePaymentGateway(stripe.apiBaseUrl(), stripe.secretKey(), properties.frontendUrl(), jsonMapper)
                : new SimulatedPaymentGateway(properties.frontendUrl());
    }
}
