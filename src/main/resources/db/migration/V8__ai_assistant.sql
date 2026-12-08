-- AI assistant ("SmartBot"). V1 already seeded a bot account, "smartbot", for AI replies; this
-- marks it as the assistant and removes its placeholder password so it can never sign in.

ALTER TABLE users
    ADD COLUMN is_bot BOOLEAN NOT NULL DEFAULT FALSE AFTER bio;

UPDATE users
SET is_bot   = TRUE,
    password = NULL,
    bio      = COALESCE(bio, 'Your AI assistant. Ask me anything, or type /help.')
WHERE email = 'bot@smartchat.internal';

-- One row per question asked. The primary key is the question's message id, so a question
-- delivered twice by Kafka is still answered only once. Also logs model usage (tokens, time).
CREATE TABLE assistant_replies (
    request_message_id BIGINT       NOT NULL,
    user_id            BIGINT       NOT NULL,
    reply_message_id   BIGINT       NULL,
    status             ENUM('ANSWERED','COMMAND','FAILED','SKIPPED') NOT NULL,
    model              VARCHAR(150) NULL,
    prompt_tokens      INT          NULL,
    completion_tokens  INT          NULL,
    duration_ms        INT          NULL,
    error              VARCHAR(255) NULL,   -- technical reason when FAILED (the user sees a friendly message)
    created_at         DATETIME(6)  NOT NULL,

    PRIMARY KEY (request_message_id),
    INDEX idx_assistant_replies_user_created (user_id, created_at),
    CONSTRAINT fk_assistant_replies_request
        FOREIGN KEY (request_message_id) REFERENCES direct_messages(id) ON DELETE CASCADE,
    CONSTRAINT fk_assistant_replies_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_assistant_replies_reply
        FOREIGN KEY (reply_message_id) REFERENCES direct_messages(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
