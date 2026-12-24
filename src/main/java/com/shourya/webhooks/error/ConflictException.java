package com.shourya.webhooks.error;

/** Becomes a 409: the request is valid, but not in the current state. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
