package com.smartchat.smartchat.exception;

/** The caller couldn't be authenticated (e.g. an invalid Google token). Mapped to HTTP 401. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
