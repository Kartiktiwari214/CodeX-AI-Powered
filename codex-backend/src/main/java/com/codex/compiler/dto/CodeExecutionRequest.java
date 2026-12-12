package com.codex.compiler.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Request payload submitted by the frontend to compile and execute source code.
 */
public class CodeExecutionRequest {

    @NotNull(message = "languageId is required")
    @Positive(message = "languageId must be a positive integer")
    private Integer languageId;

    @NotBlank(message = "sourceCode must not be empty")
    private String sourceCode;

    private String stdin = "";

    public CodeExecutionRequest() {
    }

    public CodeExecutionRequest(Integer languageId, String sourceCode, String stdin) {
        this.languageId = languageId;
        this.sourceCode = sourceCode;
        this.stdin = stdin != null ? stdin : "";
    }

    public Integer getLanguageId() {
        return languageId;
    }

    public void setLanguageId(Integer languageId) {
        this.languageId = languageId;
    }

    public String getSourceCode() {
        return sourceCode;
    }

    public void setSourceCode(String sourceCode) {
        this.sourceCode = sourceCode;
    }

    public String getStdin() {
        return stdin;
    }

    public void setStdin(String stdin) {
        this.stdin = stdin != null ? stdin : "";
    }
}
