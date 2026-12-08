package com.smartchat.smartchat.assistant;

import java.time.Instant;

/**
 * Payload on {@code chat.assistant-requests}: "answer direct message {@code requestMessageId}".
 * The worker reads the message and the conversation from the database, so nothing private is
 * copied into Kafka.
 */
public record AssistantRequestEvent(String eventId, Long requestMessageId, Long userId, Instant occurredAt) {

    public static final String TYPE = "ASSISTANT_REQUESTED";
}
