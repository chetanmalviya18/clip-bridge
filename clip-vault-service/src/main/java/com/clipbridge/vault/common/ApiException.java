package com.clipbridge.vault.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Base runtime exception carrying an explicit HTTP status code for REST responses.
 */
@Getter
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}
