package com.codex.compiler.explaincode.entity;

import com.codex.compiler.explaincode.dto.ExplainCodeResponse;

import java.time.Instant;

/**
 * Persisted L2 cache record for a generated explanation.
 * Deliberately excludes raw source code.
 */
public record CodeExplanationEntity(
        String id,
        String codeHash,
        String language,
        String difficultyLevel,
        String responseLanguage,
        ExplainCodeResponse response,
        String modelName,
        Integer tokensUsed,
        Long latencyMs,
        Instant createdAt,
        Instant expiresAt
) {
    public boolean isExpired(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }
}
