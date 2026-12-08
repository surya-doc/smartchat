package com.smartchat.smartchat.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds what the model sees: a system prompt, then the recent conversation, trimmed to fit.
 * Pure functions, so the trimming rules are easy to test.
 */
public final class AssistantPrompt {

    private AssistantPrompt() {
    }

    /** Messages that are handled by the app instead of the model. */
    public enum Command {
        NONE, CLEAR, HELP;

        public static Command of(String content) {
            String text = content == null ? "" : content.strip().toLowerCase(Locale.ROOT);
            return switch (text) {
                case "/clear", "/reset", "/new" -> CLEAR;
                case "/help", "/?" -> HELP;
                default -> NONE;
            };
        }
    }

    /**
     * One message of the conversation, oldest first.
     *
     * @param fromAssistant true for the bot's own messages
     * @param text          the message text, with any attachment described or included
     */
    public record HistoryMessage(boolean fromAssistant, String text) {
    }

    public static String systemPrompt(String botName, String username, String today) {
        return """
                You are %s, the AI assistant built into SmartChat, a chat app. You are in a private chat with %s.
                - Be friendly, clear and concise. Use Markdown (lists, **bold**, `code`, code blocks) when it helps.
                - You only see this one conversation. You can't see other chats or rooms, browse the web, or do things in the app.
                - When the user attaches a text file or a PDF, its text is included in their message.
                - If you aren't sure about something, say so instead of guessing.
                Today's date is %s.""".formatted(botName, username, today);
    }

    /**
     * The turns to send. Starts after the most recent /clear, leaves out commands and their
     * replies, then drops the oldest turns until the total fits in {@code maxChars} (the newest
     * message is cut short if it alone is too long). The first turn after the system prompt is
     * always the user's: some models refuse a conversation that starts with the assistant.
     */
    public static List<ChatTurn> build(String systemPrompt, List<HistoryMessage> history, int maxChars) {
        int start = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            HistoryMessage message = history.get(i);
            if (!message.fromAssistant() && Command.of(message.text()) == Command.CLEAR) {
                start = i + 1;
                break;
            }
        }

        List<ChatTurn> turns = new ArrayList<>();
        boolean previousWasCommand = false;
        for (HistoryMessage message : history.subList(start, history.size())) {
            if (!message.fromAssistant() && Command.of(message.text()) != Command.NONE) {
                previousWasCommand = true;
                continue;
            }
            if (message.fromAssistant() && previousWasCommand) {
                previousWasCommand = false; // the app's answer to a command
                continue;
            }
            previousWasCommand = false;
            if (!message.text().isBlank()) {
                turns.add(message.fromAssistant() ? ChatTurn.assistant(message.text()) : ChatTurn.user(message.text()));
            }
        }

        while (turns.size() > 1 && totalChars(turns) > maxChars) {
            turns.remove(0);
        }
        if (turns.size() == 1 && turns.get(0).content().length() > maxChars) {
            ChatTurn only = turns.get(0);
            turns.set(0, new ChatTurn(only.role(), only.content().substring(0, maxChars) + "\n[...the rest was cut because it was too long]"));
        }
        while (!turns.isEmpty() && turns.get(0).role() == ChatTurn.Role.ASSISTANT) {
            turns.remove(0);
        }

        List<ChatTurn> conversation = new ArrayList<>(turns.size() + 1);
        conversation.add(ChatTurn.system(systemPrompt));
        conversation.addAll(turns);
        return conversation;
    }

    private static int totalChars(List<ChatTurn> turns) {
        return turns.stream().mapToInt(turn -> turn.content().length()).sum();
    }
}
