package com.codex.compiler.explaincode.dto;

/**
 * Represents one logical block or line-level explanation entry.
 */
public record ExplanationSection(
        String title,
        String lineRange,
        String explanation
) {
}
