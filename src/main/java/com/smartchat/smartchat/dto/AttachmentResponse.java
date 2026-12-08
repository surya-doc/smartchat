package com.smartchat.smartchat.dto;

/**
 * A file attached to a message.
 *
 * @param url    signed download URL, relative to the API (valid for 1-2 hours)
 * @param image  true for images the UI can show inline
 * @param width  pixels, for images ImageIO can read (null otherwise)
 */
public record AttachmentResponse(
        Long id,
        String name,
        String contentType,
        long size,
        String url,
        boolean image,
        Integer width,
        Integer height
) {
}
