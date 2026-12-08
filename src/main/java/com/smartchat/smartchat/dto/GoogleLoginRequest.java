package com.smartchat.smartchat.dto;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /api/auth/google: the ID token ("credential") from Google's sign-in button. */
public record GoogleLoginRequest(
        @NotBlank(message = "Google credential is required")
        String credential
) {
}
