package com.smartchat.smartchat.dto.conversion;

import jakarta.validation.constraints.NotBlank;

/**
 * @param target       a format from the file's targets, e.g. "jpg"
 * @param maxDimension optional: shrink so neither side is longer than this (pixels)
 * @param quality      optional: "high", "medium" or "low" (JPEG)
 */
public record StartConversionRequest(@NotBlank(message = "Choose a format to convert to.") String target,
                                     Integer maxDimension,
                                     String quality) {
}
