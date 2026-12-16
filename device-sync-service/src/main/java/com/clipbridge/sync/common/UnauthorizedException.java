package com.clipbridge.sync.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 401 Unauthorized.
 */
public class UnauthorizedException extends ApiException {
    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, message);
    }
}
