package com.codex.compiler.explaincode.entity;

import java.time.Instant;

/**
 * Usage audit log entry storing hashed IP only (no raw IP or source code).
 */
public record ExplanationUsageLog(
        String id,
        String ipHash,
        String explanationId,
        boolean cacheHit,
        String status,
        Instant createdAt
) {
}
