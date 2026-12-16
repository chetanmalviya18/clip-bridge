package com.clipbridge.sync.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 429 Too Many Requests.
 */
public class TooManyRequestsException extends ApiException {
    public TooManyRequestsException(String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
    }
}
