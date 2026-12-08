package com.smartchat.smartchat.assistant;

/**
 * A finished answer. Token counts are null when the server doesn't report them.
 */
public record ModelReply(String text, Integer promptTokens, Integer completionTokens) {
}
