package com.codex.compiler.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for Intent Mode validation, rate limiting, syntax pre-check, and AI provider errors.
 */
public class IntentModeException extends RuntimeException {

    private final HttpStatus httpStatus;
    private final String errorCode;

    public IntentModeException(HttpStatus httpStatus, String errorCode, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    public IntentModeException(HttpStatus httpStatus, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
