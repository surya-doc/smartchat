package com.smartchat.smartchat.dto.billing;

import jakarta.validation.constraints.NotNull;

/** What the user chose on the simulated checkout page. */
public record SimulatedCheckoutRequest(
        @NotNull(message = "Outcome is required")
        Outcome outcome
) {

    public enum Outcome {
        PAY, CANCEL
    }
}
