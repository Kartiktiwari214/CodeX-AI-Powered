package com.codex.compiler.exception;

import org.springframework.http.HttpStatus;

/**
 * Domain exception representing validation, concurrency, or upstream Judge0 API errors.
 */
public class Judge0ApiException extends RuntimeException {

    private final HttpStatus httpStatus;
    private final String errorCode;

    public Judge0ApiException(HttpStatus httpStatus, String errorCode, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    public Judge0ApiException(HttpStatus httpStatus, String errorCode, String message, Throwable cause) {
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
