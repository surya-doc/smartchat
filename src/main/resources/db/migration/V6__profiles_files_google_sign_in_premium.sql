-- ============================================================
--  V6: profiles (avatar + bio), file sharing, Google sign-in and Premium payments.
-- ============================================================

-- ---------- stored_files ----------
-- One row per uploaded file. The bytes live in the FileStorage (local disk by default) under
-- storage_key; this table holds what the API needs to serve and check them.
CREATE TABLE stored_files (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id      BIGINT       NOT NULL,
    purpose       ENUM('AVATAR','ATTACHMENT') NOT NULL,
    storage_key   VARCHAR(100) NOT NULL,             -- e.g. "attachments/2026/12/<uuid>.pdf"
    original_name VARCHAR(255) NOT NULL,             -- shown to users, never used as a path
    content_type  VARCHAR(100) NOT NULL,             -- detected from the bytes, not the client's header
    size_bytes    BIGINT       NOT NULL,
    sha256        VARCHAR(64)  NOT NULL,             -- hex SHA-256: integrity check + ETag
    width         INT          NULL,                 -- images only, so the UI can reserve space
    height        INT          NULL,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uq_stored_files_storage_key (storage_key),
    INDEX idx_stored_files_purpose_created (purpose, created_at),
    CONSTRAINT fk_stored_files_owner
        FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- users ----------
-- avatar_file_id has no foreign key on purpose: stored_files already cascades from users, and a
-- second FK back to stored_files would make deleting a user a circular cascade (MySQL refuses it).
-- The cleanup job only deletes files nobody references, so the id can't go stale.
ALTER TABLE users
    DROP COLUMN avatar_url,
    ADD COLUMN premium_until  DATETIME(6)  NULL AFTER tier,       -- Premium while this is in the future
    ADD COLUMN avatar_file_id BIGINT       NULL AFTER tier,
    ADD COLUMN bio            VARCHAR(160) NULL AFTER tier,
    ADD COLUMN google_subject VARCHAR(255) NULL AFTER password,   -- Google's stable user id ("sub")
    MODIFY COLUMN password VARCHAR(255) NULL,                     -- NULL = signs in with Google only
    ADD UNIQUE KEY uq_users_google_subject (google_subject);

-- ---------- attachments on messages ----------
-- UNIQUE: one uploaded file belongs to at most one message (MySQL allows many NULLs).
ALTER TABLE messages
    ADD COLUMN attachment_id BIGINT NULL AFTER reply_to_id,
    ADD UNIQUE KEY uq_messages_attachment (attachment_id),
    ADD CONSTRAINT fk_messages_attachment
        FOREIGN KEY (attachment_id) REFERENCES stored_files(id) ON DELETE SET NULL;

ALTER TABLE direct_messages
    ADD COLUMN attachment_id BIGINT NULL AFTER reply_to_id,
    ADD UNIQUE KEY uq_dm_attachment (attachment_id),
    ADD CONSTRAINT fk_dm_attachment
        FOREIGN KEY (attachment_id) REFERENCES stored_files(id) ON DELETE SET NULL;

-- ---------- payments ----------
-- The table was created for Stripe only; it now records every checkout, whichever provider ran it.
ALTER TABLE payments
    RENAME COLUMN stripe_session_id TO checkout_session_id,
    RENAME INDEX uq_payments_stripe_session TO uq_payments_checkout_session,
    DROP COLUMN stripe_customer_id,
    ADD COLUMN provider      ENUM('SIMULATED','STRIPE') NOT NULL DEFAULT 'SIMULATED' AFTER user_id,
    ADD COLUMN plan          VARCHAR(30)   NOT NULL DEFAULT 'PREMIUM_MONTH',
    ADD COLUMN amount_minor  INT           NOT NULL DEFAULT 0,  -- paise, like Stripe's unit_amount
    ADD COLUMN currency      VARCHAR(3)    NOT NULL DEFAULT 'INR',
    ADD COLUMN checkout_url  VARCHAR(1000) NULL,
    MODIFY COLUMN status ENUM('PENDING','COMPLETED','FAILED','EXPIRED') NOT NULL DEFAULT 'PENDING',
    ADD COLUMN premium_from  DATETIME(6)   NULL AFTER paid_at,             -- the period this payment bought
    ADD COLUMN premium_until DATETIME(6)   NULL,
    ADD COLUMN created_at    DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ADD INDEX idx_payments_user_created (user_id, created_at);

-- Every webhook event id we have processed. Payment providers deliver "at least once", so the
-- same event can arrive twice; inserting its id first makes handling it idempotent.
CREATE TABLE payment_webhook_events (
    event_id    VARCHAR(255) NOT NULL,
    event_type  VARCHAR(100) NOT NULL,
    received_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- notifications ----------
ALTER TABLE notifications
    MODIFY COLUMN type ENUM('JOIN_REQUEST','JOIN_APPROVED','JOIN_REJECTED',
                            'ROOM_INVITE','MESSAGE_REACTION','DIRECT_MESSAGE',
                            'PAYMENT_SUCCEEDED') NOT NULL;
