package com.codex.compiler.dto;

import java.time.Instant;

/**
 * Response returned immediately after asynchronously queuing a submission with Judge0.
 */
public record SubmissionResponse(
        String token,
        Integer statusId,
        String status,
        String statusDescription,
        Integer languageId,
        String languageName,
        Instant submittedAt
) {
}
