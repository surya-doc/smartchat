package com.smartchat.smartchat.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.List;

/**
 * Typed view of the {@code app.*} properties in application.yml.
 * Using one record instead of scattered {@code @Value} fields keeps every
 * setting in one place and fails fast at startup if something is missing.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Jwt jwt,
        String frontendUrl,
        List<String> corsAllowedOrigins,
        Long defaultRoomId,
        Presence presence,
        RateLimit rateLimit,
        Outbox outbox,
        Files files,
        Google google,
        Billing billing
) {

    public record Jwt(String secret, long expirationMs) {
    }

    public record Presence(long heartbeatIntervalMs, long sweepIntervalMs, long timeoutMs) {
    }

    public record RateLimit(int maxMessages, long windowMs) {
    }

    public record Outbox(long pollIntervalMs, int batchSize, int retentionDays) {
    }

    /**
     * Uploads. Files are served through short-lived signed URLs, so {@code signingSecret} must be
     * secret and the same on every instance.
     */
    public record Files(
            String storageDir,
            String signingSecret,
            Duration urlTtl,
            DataSize freeMaxUploadSize,
            DataSize premiumMaxUploadSize,
            DataSize avatarMaxUploadSize,
            Duration orphanTtl,
            long cleanupIntervalMs
    ) {
    }

    /** Google sign-in. An empty client id turns the feature off (the login page hides the button). */
    public record Google(String clientId) {

        public boolean enabled() {
            return StringUtils.hasText(clientId);
        }
    }

    /**
     * Payments. {@code webhookSecret} signs and verifies webhooks. With a Stripe secret key, checkout
     * goes through Stripe (test mode keys work); without one, a built-in simulated checkout is used.
     */
    public record Billing(String webhookSecret, Stripe stripe) {

        public record Stripe(String secretKey, String apiBaseUrl) {

            public boolean enabled() {
                return StringUtils.hasText(secretKey);
            }
        }
    }
}
