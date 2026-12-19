package com.codex.compiler.explaincode.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Structured response payload returned by {@code POST /api/v1/code/explain}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExplainCodeResponse(
        String explanationId,
        String language,
        String difficultyLevel,
        String responseLanguage,
        String summary,
        List<ExplanationSection> blockExplanations,
        List<ExplanationSection> lineByLineExplanations,
        List<String> keyConcepts,
        List<String> potentialIssues,
        String timeComplexity,
        String spaceComplexity,
        List<String> interviewQuestions,
        boolean secretWarning,
        boolean cacheHit,
        String modelName,
        Integer tokensUsed,
        Long latencyMs,
        Instant generatedAt
) {
    public ExplainCodeResponse withCacheHit(boolean hit) {
        return new ExplainCodeResponse(
                explanationId,
                language,
                difficultyLevel,
                responseLanguage,
                summary,
                blockExplanations,
                lineByLineExplanations,
                keyConcepts,
                potentialIssues,
                timeComplexity,
                spaceComplexity,
                interviewQuestions,
                secretWarning,
                hit,
                modelName,
                tokensUsed,
                latencyMs,
                generatedAt
        );
    }
}
