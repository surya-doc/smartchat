package com.smartchat.smartchat.dto.chat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A direct message: text, an attachment ({@code attachmentId} from POST /api/files), or both. */
public record DirectMessageRequest(
        @NotNull(message = "Receiver ID is required")
        Long receiverId,

        @Size(max = MessageLimits.MAX_CONTENT_LENGTH, message = "Message is too long")
        String content,

        Long replyToId,   // optional: id of a message in the same conversation

        Long attachmentId // optional: an uploaded file to send with the message
) {

    /** A text message without an attachment. */
    public DirectMessageRequest(Long receiverId, String content, Long replyToId) {
        this(receiverId, content, replyToId, null);
    }
}
