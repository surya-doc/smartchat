package com.smartchat.smartchat.event;

import com.smartchat.smartchat.entity.DirectMessage;

/**
 * Published (synchronously, inside the sending transaction) after a new direct message is saved.
 * Listeners run in the same transaction, so one that throws stops the message from being sent.
 */
public record DirectMessageSentEvent(DirectMessage message) {
}
