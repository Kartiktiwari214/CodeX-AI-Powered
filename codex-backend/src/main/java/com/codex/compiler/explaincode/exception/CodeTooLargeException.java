package com.codex.compiler.explaincode.exception;

public class CodeTooLargeException extends RuntimeException {
    public CodeTooLargeException(String message) {
        super(message);
    }
}
