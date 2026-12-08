package com.smartchat.smartchat.files.conversion;

import com.smartchat.smartchat.exception.BadRequestException;

import java.util.Locale;

/**
 * Optional settings for a conversion. Converters ignore the ones that don't apply to them.
 *
 * @param maxDimension shrink images so neither side is longer than this many pixels; null keeps the size
 * @param quality      JPEG quality; null means {@link Quality#HIGH}
 */
public record ConversionOptions(Integer maxDimension, Quality quality) {

    public static final int MIN_DIMENSION = 64;
    public static final int MAX_DIMENSION = 8192;

    public static final ConversionOptions DEFAULT = new ConversionOptions(null, null);

    public ConversionOptions {
        if (maxDimension != null && (maxDimension < MIN_DIMENSION || maxDimension > MAX_DIMENSION)) {
            throw new BadRequestException("Size must be between " + MIN_DIMENSION + " and " + MAX_DIMENSION + " pixels.");
        }
    }

    /** Parses the API's quality value ("high", "medium", "low"); null or blank means the default. */
    public static Quality parseQuality(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Quality.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Quality must be high, medium or low.");
        }
    }

    public Quality qualityOrDefault() {
        return quality == null ? Quality.HIGH : quality;
    }

    public enum Quality {
        HIGH(0.92f),
        MEDIUM(0.8f),
        LOW(0.6f);

        private final float jpegQuality;

        Quality(float jpegQuality) {
            this.jpegQuality = jpegQuality;
        }

        public float jpegQuality() {
            return jpegQuality;
        }
    }
}
