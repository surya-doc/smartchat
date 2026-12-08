package com.smartchat.smartchat.assistant;

/**
 * Pushed to /user/queue/assistant while an answer is being written: the next bit of text, and
 * finally {@code done = true} once the full reply has been saved (it arrives as a normal DM).
 *
 * @param requestMessageId the user's message being answered
 * @param text             text to append to the draft (null when done)
 */
public record AssistantStreamEvent(Long requestMessageId, Long botId, String text, boolean done) {

    public static AssistantStreamEvent text(long requestMessageId, long botId, String text) {
        return new AssistantStreamEvent(requestMessageId, botId, text, false);
    }

    public static AssistantStreamEvent done(long requestMessageId, long botId) {
        return new AssistantStreamEvent(requestMessageId, botId, null, true);
    }
}
