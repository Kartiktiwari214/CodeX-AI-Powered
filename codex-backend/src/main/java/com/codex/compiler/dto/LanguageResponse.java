package com.codex.compiler.dto;

/**
 * Represents a supported programming language mapped dynamically from Judge0.
 */
public record LanguageResponse(
        Integer id,
        String name,
        String key,
        String displayName,
        String monacoLanguage,
        String fileExtension,
        String starterCode
) {
}
