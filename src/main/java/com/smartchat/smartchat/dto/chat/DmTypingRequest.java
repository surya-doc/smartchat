package com.smartchat.smartchat.dto.chat;

import jakarta.validation.constraints.NotNull;

/** Sent to /app/dm.typing while the user types a direct message to {@code recipientId}. */
public record DmTypingRequest(
        @NotNull Long recipientId,
        boolean typing
) {
}
