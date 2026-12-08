package com.smartchat.smartchat.assistant;

import java.util.Locale;

/** One message of the conversation sent to the model. */
public record ChatTurn(Role role, String content) {

    public static ChatTurn system(String content) {
        return new ChatTurn(Role.SYSTEM, content);
    }

    public static ChatTurn user(String content) {
        return new ChatTurn(Role.USER, content);
    }

    public static ChatTurn assistant(String content) {
        return new ChatTurn(Role.ASSISTANT, content);
    }

    public enum Role {
        SYSTEM, USER, ASSISTANT;

        /** The role name in the chat completions API. */
        public String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
