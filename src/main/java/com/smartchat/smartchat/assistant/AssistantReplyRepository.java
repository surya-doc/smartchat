package com.smartchat.smartchat.assistant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface AssistantReplyRepository extends JpaRepository<AssistantReply, Long> {

    /**
     * Claims the question: 1 if this call recorded it, 0 if it was already answered. The
     * primary key makes this safe against two workers answering the same redelivered question.
     */
    @Modifying
    @Query(value = """
            INSERT IGNORE INTO assistant_replies
                (request_message_id, user_id, status, model, prompt_tokens, completion_tokens, duration_ms, error, created_at)
            VALUES (:requestId, :userId, :status, :model, :promptTokens, :completionTokens, :durationMs, :error, :createdAt)
            """, nativeQuery = true)
    int insertIgnore(@Param("requestId") long requestMessageId,
                     @Param("userId") long userId,
                     @Param("status") String status,
                     @Param("model") String model,
                     @Param("promptTokens") Integer promptTokens,
                     @Param("completionTokens") Integer completionTokens,
                     @Param("durationMs") Integer durationMs,
                     @Param("error") String error,
                     @Param("createdAt") LocalDateTime createdAt);

    @Modifying
    @Query(value = "UPDATE assistant_replies SET reply_message_id = :replyId WHERE request_message_id = :requestId",
            nativeQuery = true)
    void setReplyMessage(@Param("requestId") long requestMessageId, @Param("replyId") long replyMessageId);
}
