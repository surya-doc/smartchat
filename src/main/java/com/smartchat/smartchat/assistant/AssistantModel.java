package com.smartchat.smartchat.assistant;

import java.util.List;
import java.util.function.Consumer;

/** Something that writes the assistant's answers. */
public interface AssistantModel {

    /** Shown to users, e.g. "llama-3.3-70b-versatile (api.groq.com)". */
    String displayName();

    /** False when no AI model is set up and the replies only explain how to set one up. */
    boolean connected();

    /**
     * Writes the next assistant message for {@code conversation} (system prompt first, the user's
     * latest message last). Text is passed to {@code onText} as it is generated, then returned whole.
     *
     * @throws AssistantModelException when no answer could be produced; its user message is posted instead
     */
    ModelReply reply(List<ChatTurn> conversation, Consumer<String> onText);
}
