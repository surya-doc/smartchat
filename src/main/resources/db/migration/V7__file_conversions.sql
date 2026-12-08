-- In-chat file converter: one row per conversion of an uploaded attachment.
-- The result is a new stored_files row (an unsent attachment). Whichever of the original and the
-- result is never sent is deleted by the normal cleanup job, which is why result_file_id is
-- ON DELETE SET NULL and a deleted source takes its conversions with it.

CREATE TABLE file_conversions (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id       BIGINT       NOT NULL,
    source_file_id BIGINT       NOT NULL,
    target_format  ENUM('PNG','JPG','PDF','TXT','JSON','CSV') NOT NULL,
    max_dimension  INT          NULL,                    -- shrink so neither side is longer (pixels)
    quality        ENUM('HIGH','MEDIUM','LOW') NULL,     -- JPEG quality
    status         ENUM('PENDING','RUNNING','DONE','FAILED') NOT NULL,
    result_file_id BIGINT       NULL,
    error          VARCHAR(255) NULL,                    -- shown to the user when FAILED
    created_at     DATETIME(6)  NOT NULL,
    finished_at    DATETIME(6)  NULL,

    PRIMARY KEY (id),
    INDEX idx_file_conversions_owner_status (owner_id, status),   -- "how many are running for this user"
    INDEX idx_file_conversions_status_created (status, created_at), -- the stale-job sweep
    CONSTRAINT fk_file_conversions_owner
        FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_file_conversions_source
        FOREIGN KEY (source_file_id) REFERENCES stored_files(id) ON DELETE CASCADE,
    CONSTRAINT fk_file_conversions_result
        FOREIGN KEY (result_file_id) REFERENCES stored_files(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
