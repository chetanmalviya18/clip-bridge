package com.clipbridge.vault.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 403 Forbidden.
 */
public class ForbiddenException extends ApiException {
    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, message);
    }
}
