package com.smartchat.smartchat.exception;

/** The upload isn't one of the allowed file types. Mapped to HTTP 415. */
public class UnsupportedFileTypeException extends RuntimeException {

    public UnsupportedFileTypeException(String message) {
        super(message);
    }
}
