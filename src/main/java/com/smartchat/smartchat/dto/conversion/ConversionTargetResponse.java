package com.smartchat.smartchat.dto.conversion;

import com.smartchat.smartchat.files.conversion.Converter;

/**
 * One entry of a file's "Convert to" menu.
 *
 * @param format  send this back as {@code target} to start the conversion
 * @param resize  whether a maximum size can be chosen
 * @param quality whether a quality (high, medium, low) can be chosen
 */
public record ConversionTargetResponse(String format, String label, boolean resize, boolean quality) {

    public static ConversionTargetResponse of(Converter converter) {
        return new ConversionTargetResponse(converter.target().id(), converter.label(),
                converter.supportsResize(), converter.supportsQuality());
    }
}
