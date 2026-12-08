package com.smartchat.smartchat.exception;

/** The upload is bigger than the user's plan allows. Mapped to HTTP 413. */
public class FileTooLargeException extends RuntimeException {

    public FileTooLargeException(String message) {
        super(message);
    }
}
