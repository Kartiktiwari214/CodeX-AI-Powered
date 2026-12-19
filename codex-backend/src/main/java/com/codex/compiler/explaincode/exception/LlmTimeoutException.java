package com.codex.compiler.explaincode.exception;

public class LlmTimeoutException extends RuntimeException {
    public LlmTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
