package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.exception.BadRequestException;

import java.util.Arrays;

/** What can be bought. Prices live in code, never in the request, so a client can't choose its own price. */
public enum PremiumPlan {

    PREMIUM_MONTH("SmartChat Premium · 30 days", 19_900, "INR", 30);

    private final String displayName;
    private final int amountMinor;
    private final String currency;
    private final int durationDays;

    PremiumPlan(String displayName, int amountMinor, String currency, int durationDays) {
        this.displayName = displayName;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.durationDays = durationDays;
    }

    public static PremiumPlan fromCode(String code) {
        return Arrays.stream(values())
                .filter(plan -> plan.name().equalsIgnoreCase(code == null ? "" : code.trim()))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Unknown plan."));
    }

    public String displayName() {
        return displayName;
    }

    /** In paise: 19900 = ₹199.00. */
    public int amountMinor() {
        return amountMinor;
    }

    public String currency() {
        return currency;
    }

    public int durationDays() {
        return durationDays;
    }
}
