package com.codex.compiler.explaincode.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request payload for {@code POST /api/v1/code/explain}.
 */
public class ExplainCodeRequest {

    @NotBlank(message = "Code cannot be blank.")
    private String code;

    @NotBlank(message = "Language must be specified.")
    private String language;

    private String difficultyLevel;
    private String responseLanguage;
    private boolean forceRefresh;

    public ExplainCodeRequest() {
    }

    public ExplainCodeRequest(
            String code,
            String language,
            String difficultyLevel,
            String responseLanguage,
            boolean forceRefresh) {
        this.code = code;
        this.language = language;
        this.difficultyLevel = difficultyLevel;
        this.responseLanguage = responseLanguage;
        this.forceRefresh = forceRefresh;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getDifficultyLevel() {
        return difficultyLevel;
    }

    public void setDifficultyLevel(String difficultyLevel) {
        this.difficultyLevel = difficultyLevel;
    }

    public String getResponseLanguage() {
        return responseLanguage;
    }

    public void setResponseLanguage(String responseLanguage) {
        this.responseLanguage = responseLanguage;
    }

    public boolean isForceRefresh() {
        return forceRefresh;
    }

    public void setForceRefresh(boolean forceRefresh) {
        this.forceRefresh = forceRefresh;
    }
}
