package com.codex.compiler.explaincode.parser;

import com.codex.compiler.explaincode.dto.DifficultyLevel;
import com.codex.compiler.explaincode.dto.ExplainCodeResponse;
import com.codex.compiler.explaincode.dto.ExplanationSection;
import com.codex.compiler.explaincode.dto.ResponseLanguage;
import com.codex.compiler.explaincode.exception.LlmProviderException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Parses and strictly validates structured JSON explanations returned by an LLM provider.
 */
@Component
public class ExplanationResponseParser {

    private final ObjectMapper objectMapper;
    private final OutputSanitizer sanitizer;

    public ExplanationResponseParser(ObjectMapper objectMapper, OutputSanitizer sanitizer) {
        this.objectMapper = objectMapper;
        this.sanitizer = sanitizer;
    }

    public ExplainCodeResponse parseAndSanitize(
            String rawJson,
            String normalizedLanguage,
            DifficultyLevel difficultyLevel,
            ResponseLanguage responseLanguage,
            boolean secretWarning,
            String modelName,
            Integer tokensUsed,
            long latencyMs) {

        if (!StringUtils.hasText(rawJson)) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI provider returned an empty explanation.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson.trim());
        } catch (JsonProcessingException ex) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI provider returned malformed JSON explanation output.", ex);
        }

        if (root == null || !root.isObject()) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI explanation payload is not a valid JSON object.");
        }

        String summary = root.hasNonNull("summary") && root.get("summary").isTextual()
                ? sanitizer.sanitizeText(root.get("summary").asText())
                : "";
        if (!StringUtils.hasText(summary)) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI explanation response is missing required 'summary' field.");
        }

        List<ExplanationSection> blocks = parseSections(root.get("blockExplanations"), 40);
        if (blocks.isEmpty()) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI explanation response is missing 'blockExplanations'.");
        }

        List<ExplanationSection> lineByLine = parseSections(root.get("lineByLineExplanations"), 120);
        List<String> keyConcepts = parseStringList(root.get("keyConcepts"), 30);
        List<String> potentialIssues = parseStringList(root.get("potentialIssues"), 30);
        List<String> interviewQuestions = parseStringList(root.get("interviewQuestions"), 15);

        String timeComplexity = root.hasNonNull("timeComplexity") && root.get("timeComplexity").isTextual()
                ? sanitizer.sanitizeText(root.get("timeComplexity").asText())
                : null;
        String spaceComplexity = root.hasNonNull("spaceComplexity") && root.get("spaceComplexity").isTextual()
                ? sanitizer.sanitizeText(root.get("spaceComplexity").asText())
                : null;

        return new ExplainCodeResponse(
                UUID.randomUUID().toString(),
                normalizedLanguage,
                difficultyLevel.name(),
                responseLanguage.name(),
                summary,
                blocks,
                lineByLine.isEmpty() ? List.of() : lineByLine,
                keyConcepts,
                potentialIssues,
                StringUtils.hasText(timeComplexity) ? timeComplexity : null,
                StringUtils.hasText(spaceComplexity) ? spaceComplexity : null,
                interviewQuestions.isEmpty() ? List.of() : interviewQuestions,
                secretWarning,
                false,
                modelName,
                tokensUsed,
                latencyMs,
                Instant.now()
        );
    }

    private List<ExplanationSection> parseSections(JsonNode arrayNode, int limit) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return List.of();
        }
        List<ExplanationSection> result = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            if (result.size() >= limit) {
                break;
            }
            if (item == null || !item.isObject()) {
                continue;
            }
            String title = item.hasNonNull("title") ? sanitizer.sanitizeText(item.get("title").asText()) : "Block";
            String lineRange = item.hasNonNull("lineRange") ? sanitizer.sanitizeText(item.get("lineRange").asText()) : "-";
            String explanation = item.hasNonNull("explanation") ? sanitizer.sanitizeText(item.get("explanation").asText()) : "";
            if (StringUtils.hasText(explanation)) {
                result.add(new ExplanationSection(
                        StringUtils.hasText(title) ? title : "Block",
                        StringUtils.hasText(lineRange) ? lineRange : "-",
                        explanation
                ));
            }
        }
        return List.copyOf(result);
    }

    private List<String> parseStringList(JsonNode arrayNode, int limit) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            if (list.size() >= limit) {
                break;
            }
            if (item != null && item.isTextual()) {
                String clean = sanitizer.sanitizeText(item.asText());
                if (StringUtils.hasText(clean)) {
                    list.add(clean);
                }
            }
        }
        return List.copyOf(list);
    }
}
