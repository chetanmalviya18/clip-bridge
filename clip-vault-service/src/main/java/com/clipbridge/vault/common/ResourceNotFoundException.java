package com.clipbridge.vault.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 404 Not Found.
 */
public class ResourceNotFoundException extends ApiException {
    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
