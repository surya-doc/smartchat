package com.smartchat.smartchat.assistant;

/**
 * Removes {@code <think>...</think>} blocks from streamed text. "Reasoning" models such as Qwen3
 * or DeepSeek-R1 served by Ollama write their private reasoning there before the actual answer;
 * users should only see the answer.
 *
 * <p>Text arrives in arbitrary pieces, so a tag can be split across two of them. Anything that
 * might be the start of a tag is held back until the next piece shows whether it is one.
 */
public final class ThinkingFilter {

    private static final String OPEN = "<think>";
    private static final String CLOSE = "</think>";

    private final StringBuilder pending = new StringBuilder();
    private boolean thinking;

    /** Feeds the next piece and returns the visible text that is now certain. */
    public String accept(String piece) {
        pending.append(piece);
        StringBuilder visible = new StringBuilder();
        while (true) {
            String tag = thinking ? CLOSE : OPEN;
            int at = pending.indexOf(tag);
            if (at >= 0) {
                if (!thinking) {
                    visible.append(pending, 0, at);
                }
                pending.delete(0, at + tag.length());
                thinking = !thinking;
                continue;
            }
            int keep = partialTagLength(pending, tag);
            int safe = pending.length() - keep;
            if (!thinking) {
                visible.append(pending, 0, safe);
            }
            pending.delete(0, safe);
            return visible.toString();
        }
    }

    /** Whatever is left at the end (an unfinished "<thi" was just text after all). */
    public String finish() {
        String rest = thinking ? "" : pending.toString();
        pending.setLength(0);
        return rest;
    }

    /** How many characters at the end of {@code text} could be the beginning of {@code tag}. */
    private static int partialTagLength(CharSequence text, String tag) {
        for (int length = Math.min(tag.length() - 1, text.length()); length > 0; length--) {
            boolean matches = true;
            for (int i = 0; i < length; i++) {
                if (text.charAt(text.length() - length + i) != tag.charAt(i)) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return length;
            }
        }
        return 0;
    }
}
