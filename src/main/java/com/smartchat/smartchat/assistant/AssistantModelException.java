package com.smartchat.smartchat.assistant;

/**
 * The model couldn't answer. {@link #userMessage()} is what the assistant says in the chat;
 * {@link #getMessage()} is the technical reason, for the logs.
 */
public class AssistantModelException extends RuntimeException {

    private final String userMessage;

    public AssistantModelException(String userMessage, String technicalReason) {
        super(technicalReason);
        this.userMessage = userMessage;
    }

    public AssistantModelException(String userMessage, String technicalReason, Throwable cause) {
        super(technicalReason, cause);
        this.userMessage = userMessage;
    }

    public String userMessage() {
        return userMessage;
    }
}
