package com.smartchat.smartchat.files.conversion;

import java.io.IOException;

/**
 * Converts one kind of file to one {@link ConversionFormat}. Implementations are Spring beans;
 * {@link ConverterRegistry} picks the one for a file's type and the requested format.
 */
public interface Converter {

    /** Whether this converter reads files of this (detected) content type. */
    boolean accepts(String contentType);

    ConversionFormat target();

    /** Shown in the "Convert to" menu, e.g. "JPEG image". */
    String label();

    /** Whether {@link ConversionOptions#maxDimension()} applies. */
    default boolean supportsResize() {
        return false;
    }

    /** Whether {@link ConversionOptions#quality()} applies. */
    default boolean supportsQuality() {
        return false;
    }

    /**
     * @throws ConversionException for problems with the file the user should hear about
     * @throws IOException         for anything else (shown as a generic failure)
     */
    ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) throws IOException;
}
