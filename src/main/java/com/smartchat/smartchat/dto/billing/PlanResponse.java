package com.smartchat.smartchat.dto.billing;

import java.util.List;

public record PlanResponse(
        String code,
        String name,
        int amountMinor,      // paise: 19900 = ₹199.00
        String currency,
        int durationDays,
        List<String> perks
) {
}
