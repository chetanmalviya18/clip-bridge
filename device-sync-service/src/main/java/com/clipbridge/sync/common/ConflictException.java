package com.clipbridge.sync.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 409 Conflict.
 */
public class ConflictException extends ApiException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
