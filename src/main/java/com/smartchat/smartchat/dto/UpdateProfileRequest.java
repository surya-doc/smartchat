package com.smartchat.smartchat.dto;

import jakarta.validation.constraints.Size;

/** Body of PUT /api/users/me. An empty bio removes it. */
public record UpdateProfileRequest(
        @Size(max = 160, message = "Bio must be at most 160 characters")
        String bio
) {
}
