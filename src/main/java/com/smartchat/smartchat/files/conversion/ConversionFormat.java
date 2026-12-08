package com.smartchat.smartchat.files.conversion;

import java.util.Locale;
import java.util.Optional;

/** What a file can be converted to. The API uses the lower-case name ("png", "jpg", ...). */
public enum ConversionFormat {
    PNG,
    JPG,
    PDF,
    TXT,
    JSON,
    CSV;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<ConversionFormat> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        for (ConversionFormat format : values()) {
            if (format.id().equalsIgnoreCase(id.strip())) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }
}
