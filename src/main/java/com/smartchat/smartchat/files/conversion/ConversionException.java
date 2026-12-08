package com.smartchat.smartchat.files.conversion;

/**
 * A conversion that can't be done for a reason the user can act on (password-protected PDF,
 * invalid JSON, image too large...). The message is shown to the user as is.
 */
public class ConversionException extends RuntimeException {

    public ConversionException(String message) {
        super(message);
    }

    public ConversionException(String message, Throwable cause) {
        super(message, cause);
    }
}
