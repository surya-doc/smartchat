package com.smartchat.smartchat.dto.billing;

import jakarta.validation.constraints.NotBlank;

public record CheckoutRequest(
        @NotBlank(message = "Plan is required")
        String plan
) {
}
