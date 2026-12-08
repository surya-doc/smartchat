package com.smartchat.smartchat.assistant;

import java.util.List;
import java.util.function.Consumer;

/**
 * Used when no AI model is configured: instead of failing, the assistant explains how to switch
 * it on for free. Keeps the whole flow (queue, streaming, saved reply) working out of the box.
 */
public class SetupGuideModel implements AssistantModel {

    static final String GUIDE = """
            Hi! I'm SmartBot. I'm not connected to an AI model yet, so I can't really answer.

            To switch me on **for free**, set these environment variables for the backend and restart it:

            **Option 1: Groq** (hosted, free tier, no card needed; create a key at console.groq.com)
            - `ASSISTANT_BASE_URL=https://api.groq.com/openai/v1`
            - `ASSISTANT_API_KEY=` your key
            - `ASSISTANT_MODEL=` a model id from the Groq console

            **Option 2: Ollama** (runs on your own computer, fully offline)
            - `ASSISTANT_BASE_URL=http://localhost:11434/v1`
            - `ASSISTANT_MODEL=llama3.2:3b` (after `ollama pull llama3.2:3b`)

            The README's "AI assistant" section has the details.""";

    @Override
    public String displayName() {
        return "not connected";
    }

    @Override
    public boolean connected() {
        return false;
    }

    @Override
    public ModelReply reply(List<ChatTurn> conversation, Consumer<String> onText) {
        // Streamed in pieces like a real answer, so the UI behaves the same.
        for (String piece : GUIDE.split("(?<=\\s)")) {
            onText.accept(piece);
        }
        return new ModelReply(GUIDE, null, null);
    }
}
