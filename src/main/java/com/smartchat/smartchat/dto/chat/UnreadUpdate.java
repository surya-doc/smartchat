package com.smartchat.smartchat.dto.chat;

/**
 * Pushed to {@code /user/queue/unread} whenever a user's unread count for a room changes,
 * so the sidebar badge updates without polling.
 *
 * @param count the new total, or 0 after the user has read the room
 */
public record UnreadUpdate(Long roomId, long count) {
}
