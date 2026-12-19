package com.codex.compiler.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Big-O time and auxiliary space complexity pair.
 */
public record ComplexityDetails(
        @NotBlank(message = "time complexity must not be blank")
        String time,
        @NotBlank(message = "space complexity must not be blank")
        String space
) {
}
