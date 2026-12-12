package com.codex.compiler.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Normalized execution result returned while polling {@code GET /api/result/{token}}.
 */
public record ExecutionResultResponse(
        String token,
        String stdout,
        String stderr,
        @JsonProperty("compile_output") String compileOutput,
        String status,
        Integer statusId,
        String statusDescription,
        String time,
        Integer memory,
        Long judge0ResponseTimeMs,
        boolean terminal,
        boolean truncated
) {
}
