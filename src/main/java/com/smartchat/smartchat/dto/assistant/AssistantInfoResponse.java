package com.smartchat.smartchat.dto.assistant;

import java.time.LocalDateTime;

/**
 * What the UI needs to show the assistant: who to message, whether a model is connected, and
 * how many of today's questions are left.
 *
 * @param connected false when no AI model is configured (it then replies with setup steps)
 * @param model     e.g. "llama3.2:3b (localhost)", or "not connected"
 */
public record AssistantInfoResponse(
        Long botUserId,
        String botUsername,
        String botAvatarUrl,
        boolean connected,
        String model,
        int dailyLimit,
        long usedToday,
        LocalDateTime resetsAt
) {
}
