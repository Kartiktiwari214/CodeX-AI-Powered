package com.codex.compiler.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Validated response returned by Intent Mode optimization endpoint.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record IntentModeResponse(
        String status,
        String language,
        @JsonProperty("isAlreadyOptimal") boolean isAlreadyOptimal,
        String optimizedCode,
        ComplexityDetails originalComplexity,
        ComplexityDetails optimizedComplexity,
        List<String> optimizationDetails,
        List<String> tradeOffsAndLimitations,
        String complexityAssumptions
) {
}
