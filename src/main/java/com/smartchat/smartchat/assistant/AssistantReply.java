package com.smartchat.smartchat.assistant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * One answered question. The primary key is the question's message id, so a question can only
 * ever get one reply even if Kafka delivers it twice. Also records model usage, to see how much of
 * a free tier the app uses.
 */
@Entity
@Table(name = "assistant_replies")
@Getter
@NoArgsConstructor
public class AssistantReply {

    @Id
    private Long requestMessageId;

    @Column(nullable = false)
    private Long userId;

    private Long replyMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(length = 150)
    private String model;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer durationMs;

    private String error;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    public enum Status {
        /** Answered by the model. */
        ANSWERED,
        /** A command such as /clear or /help, answered without the model. */
        COMMAND,
        /** The model failed; the user got an apology instead. */
        FAILED,
        /** The question was deleted (or isn't to the assistant) before it was answered. */
        SKIPPED
    }
}
