package com.smartchat.smartchat.dto.conversion;

import com.smartchat.smartchat.dto.AttachmentResponse;

import java.time.LocalDateTime;

/**
 * A conversion and where it's at. Also pushed to /user/queue/conversions whenever it changes.
 *
 * @param status PENDING, RUNNING, DONE or FAILED
 * @param result the new attachment (send its id as attachmentId) once DONE
 * @param error  why it failed, once FAILED
 */
public record ConversionJobResponse(
        Long id,
        Long sourceFileId,
        String target,
        String status,
        AttachmentResponse result,
        String error,
        LocalDateTime createdAt,
        LocalDateTime finishedAt
) {
}
