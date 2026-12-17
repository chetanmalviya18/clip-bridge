package com.clipbridge.sync.common;

import org.springframework.http.HttpStatus;

/**
 * Exception mapped to HTTP 413 Payload Too Large.
 */
public class PayloadTooLargeException extends ApiException {
    public PayloadTooLargeException(String message) {
        super(HttpStatus.PAYLOAD_TOO_LARGE, message);
    }
}
