package com.codex.compiler.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request payload for {@code POST /api/ai/intent-optimize}.
 */
public class IntentModeRequest {

    @NotBlank(message = "language must not be blank")
    private String language;

    @NotBlank(message = "Please write code before using Intent Mode.")
    private String code;

    public IntentModeRequest() {
    }

    public IntentModeRequest(String language, String code) {
        this.language = language;
        this.code = code;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
