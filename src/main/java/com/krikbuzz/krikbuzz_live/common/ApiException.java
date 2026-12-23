package com.krikbuzz.krikbuzz_live.common;

import org.springframework.http.HttpStatus;

/**
 * Uniform API error: thrown by services/controllers, rendered by
 * {@link GlobalExceptionHandler} as {"error": "message"} with the mapped status.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
