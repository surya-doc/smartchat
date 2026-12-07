package com.smartchat.smartchat.dto.chat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A room message sent over STOMP (/app/chat.send). Text, an attachment, or both:
 * {@code attachmentId} is the id returned by POST /api/files.
 */
public record SendMessageRequest(
        @NotNull(message = "Room ID is required")
        Long roomId,

        @Size(max = MessageLimits.MAX_CONTENT_LENGTH, message = "Message is too long")
        String content,

        Long replyToId,   // optional: id of the message being replied to

        Long attachmentId // optional: an uploaded file to send with the message
) {

    /** A text message without an attachment. */
    public SendMessageRequest(Long roomId, String content, Long replyToId) {
        this(roomId, content, replyToId, null);
    }
}
