package com.smartchat.smartchat.dto.billing;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Everything the Premium page needs in one call.
 *
 * @param provider SIMULATED, STRIPE or RAZORPAY
 * @param testMode true when no real money can move
 */
public record BillingOverviewResponse(
        String provider,
        boolean testMode,
        boolean premium,
        LocalDateTime premiumUntil,
        List<PlanResponse> plans
) {
}
