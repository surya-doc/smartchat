-- ============================================================
--  V5: direct messages get the same actions as room messages:
--  replies, edits (soft-deleting already existed) and emoji reactions.
-- ============================================================
ALTER TABLE direct_messages
    ADD COLUMN reply_to_id BIGINT  NULL AFTER receiver_id,
    ADD COLUMN is_edited   BOOLEAN NOT NULL DEFAULT FALSE AFTER is_read,
    ADD CONSTRAINT fk_dm_reply_to
        FOREIGN KEY (reply_to_id) REFERENCES direct_messages(id) ON DELETE SET NULL;

-- Same shape as message_reactions: one row per user + emoji, so toggling is insert/delete.
CREATE TABLE direct_message_reactions (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    direct_message_id BIGINT      NOT NULL,
    user_id           BIGINT      NOT NULL,
    emoji             VARCHAR(32) NOT NULL,
    reacted_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    UNIQUE KEY uq_dm_reactions (direct_message_id, user_id, emoji),
    CONSTRAINT fk_dm_reactions_message
        FOREIGN KEY (direct_message_id) REFERENCES direct_messages(id) ON DELETE CASCADE,
    CONSTRAINT fk_dm_reactions_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
