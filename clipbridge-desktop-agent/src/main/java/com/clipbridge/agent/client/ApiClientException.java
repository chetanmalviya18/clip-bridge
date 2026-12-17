package com.clipbridge.agent.client;

import lombok.Getter;

/**
 * Typed HTTP error returned by device-sync-service REST API calls.
 */
@Getter
public class ApiClientException extends RuntimeException {

    private final int statusCode;

    public ApiClientException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public boolean isUnauthorized() {
        return statusCode == 401;
    }
}
