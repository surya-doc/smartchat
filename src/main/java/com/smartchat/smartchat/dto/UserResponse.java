package com.smartchat.smartchat.dto;

import java.time.LocalDateTime;

/**
 * The signed-in user's own profile.
 *
 * @param tier             FREE or PREMIUM, taking expiry into account
 * @param premiumUntil     end of the paid Premium period (null if never bought)
 * @param hasPassword      false for accounts created with Google sign-in
 * @param uploadLimitBytes the largest file this user may attach right now
 */
public record UserResponse(
        Long id,
        String username,
        String email,
        String tier,
        String avatarUrl,
        String bio,
        LocalDateTime premiumUntil,
        boolean hasPassword,
        boolean googleLinked,
        long uploadLimitBytes,
        LocalDateTime createdAt
) {
}
