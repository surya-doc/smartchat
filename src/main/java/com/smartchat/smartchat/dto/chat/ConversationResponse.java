package com.smartchat.smartchat.dto.chat;

import java.time.LocalDateTime;

/**
 * One row of the user's direct-message list: who it is with, the latest message, and how many
 * messages from them are still unread.
 */
public record ConversationResponse(
        Long userId,
        String username,
        String avatarUrl,
        Long lastMessageId,
        String lastMessage,
        LocalDateTime lastSentAt,
        boolean lastFromMe,
        long unreadCount,
        boolean bot
) {
}
