package com.smartchat.smartchat.config;

import com.smartchat.smartchat.files.conversion.ConversionLimits;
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
        Billing billing,
        Conversion conversion,
        Assistant assistant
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

    /**
     * The in-chat file converter. Conversions run on a small pool of worker threads per instance;
     * the limits stop one upload from using a lot of memory or CPU (see ConversionLimits).
     */
    public record Conversion(
            int threads,
            int queueCapacity,
            int maxActivePerUser,
            int maxPerMinute,
            long maxPixels,
            int maxPdfPages,
            int pdfDpi,
            int maxTextPages,
            Duration staleAfter
    ) {

        public ConversionLimits limits() {
            return new ConversionLimits(maxPixels, maxPdfPages, pdfDpi, maxTextPages);
        }
    }

    /**
     * The AI assistant. It talks to any server with an OpenAI-compatible chat API: a model on your
     * own machine with Ollama, or a hosted free tier such as Groq. With no base URL or model set,
     * it answers with instructions for setting one up instead.
     */
    public record Assistant(
            String baseUrl,
            String apiKey,
            String model,
            Duration connectTimeout,
            Duration replyTimeout,
            int maxReplyTokens,
            double temperature,
            int contextMessages,
            int contextChars,
            int attachmentChars,
            int freeDailyMessages,
            int premiumDailyMessages,
            int concurrency
    ) {

        public boolean modelConfigured() {
            return StringUtils.hasText(baseUrl) && StringUtils.hasText(model);
        }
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
    public record Billing(String webhookSecret, Stripe stripe, Razorpay razorpay) {

        public record Stripe(String secretKey, String apiBaseUrl) {

            public boolean enabled() {
                return StringUtils.hasText(secretKey);
            }
        }

        /**
         * Razorpay (India). Test keys ("rzp_test_...") need no KYC and never move real money.
         *
         * @param webhookSecret optional: only needed where Razorpay can reach the backend (deployed)
         */
        public record Razorpay(String keyId, String keySecret, String webhookSecret, String apiBaseUrl) {

            public boolean enabled() {
                return StringUtils.hasText(keyId) && StringUtils.hasText(keySecret);
            }

            public boolean testMode() {
                return keyId != null && keyId.startsWith("rzp_test_");
            }
        }
    }
}
