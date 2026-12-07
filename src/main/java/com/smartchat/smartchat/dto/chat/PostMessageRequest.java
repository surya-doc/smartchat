package com.smartchat.smartchat.dto.chat;

import jakarta.validation.constraints.Size;

/**
 * Body of POST /api/rooms/{roomId}/messages (the room comes from the URL).
 * Text, an attachment, or both; the service rejects a message with neither.
 */
public record PostMessageRequest(
        @Size(max = MessageLimits.MAX_CONTENT_LENGTH, message = "Message is too long")
        String content,

        Long replyToId,

        Long attachmentId
) {
}
