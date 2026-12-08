package com.smartchat.smartchat.dto;

import java.time.LocalDateTime;

/** Public view of another user: no email, nothing private. */
public record UserSummary(
        Long id,
        String username,
        String avatarUrl,
        String bio,
        boolean premium,
        LocalDateTime memberSince,
        boolean bot
) {
}
