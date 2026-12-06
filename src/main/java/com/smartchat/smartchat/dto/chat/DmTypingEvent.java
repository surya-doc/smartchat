package com.smartchat.smartchat.dto.chat;

/** Pushed to the recipient's /user/queue/dm-typing. Never stored. */
public record DmTypingEvent(Long userId, String username, boolean typing) {
}
