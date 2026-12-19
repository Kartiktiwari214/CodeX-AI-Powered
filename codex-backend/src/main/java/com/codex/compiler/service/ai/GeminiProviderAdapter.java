package com.codex.compiler.service.ai;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.exception.IntentModeException;
import com.codex.compiler.service.PromptBuilderService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gemini API adapter using structured JSON output via {@code responseMimeType = "application/json"}.
 */
@Component
public class GeminiProviderAdapter implements AiProviderAdapter {

    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    private static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";

    @Override
    public String providerKey() {
        return "gemini";
    }

    @Override
    public String defaultModel() {
        return DEFAULT_MODEL;
    }

    @Override
    public String generateStructuredJson(
            RestClient restClient,
            CompilerProperties.Ai aiConfig,
            String resolvedApiKey,
            PromptBuilderService.BuiltPrompt prompt) {

        String baseUrl = StringUtils.hasText(aiConfig.getBaseUrl())
                ? aiConfig.getBaseUrl().trim().replaceAll("/+$", "")
                : DEFAULT_BASE_URL;
        String model = StringUtils.hasText(aiConfig.getModel())
                ? aiConfig.getModel().trim()
                : DEFAULT_MODEL;

        String url = String.format("%s/v1beta/models/%s:generateContent", baseUrl, model);

        Map<String, Object> body = buildRequestBody(prompt, aiConfig.getMaxOutputTokens());
        JsonNode response = restClient.post()
                .uri(url)
                .header("x-goog-api-key", resolvedApiKey)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini returned an empty HTTP body.");
        }

        JsonNode candidates = response.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            String blockReason = response.path("promptFeedback").path("blockReason").asText("");
            String detail = StringUtils.hasText(blockReason)
                    ? "Gemini did not return any candidates (blockReason=" + blockReason + ")."
                    : "Gemini did not return any response candidates.";
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE", detail);
        }

        JsonNode parts = candidates.get(0).path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini candidate did not include text content parts.");
        }

        StringBuilder textBuilder = new StringBuilder();
        for (JsonNode part : parts) {
            if (part.hasNonNull("text")) {
                textBuilder.append(part.get("text").asText());
            }
        }

        String content = textBuilder.toString().trim();
        if (!StringUtils.hasText(content)) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini returned blank text content.");
        }
        return content;
    }

    private Map<String, Object> buildRequestBody(PromptBuilderService.BuiltPrompt prompt, int maxOutputTokens) {
        Map<String, Object> complexitySchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "time", Map.of("type", "STRING"),
                        "space", Map.of("type", "STRING")
                ),
                "required", List.of("time", "space")
        );

        Map<String, Object> responseSchema = new LinkedHashMap<>();
        responseSchema.put("type", "OBJECT");
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("status", Map.of("type", "STRING"));
        props.put("isAlreadyOptimal", Map.of("type", "BOOLEAN"));
        props.put("optimizedCode", Map.of("type", "STRING"));
        props.put("originalComplexity", complexitySchema);
        props.put("optimizedComplexity", complexitySchema);
        props.put("optimizationDetails", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        props.put("tradeOffsAndLimitations", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        props.put("complexityAssumptions", Map.of("type", "STRING"));
        responseSchema.put("properties", props);
        responseSchema.put("required", List.of(
                "status",
                "isAlreadyOptimal",
                "optimizedCode",
                "originalComplexity",
                "optimizedComplexity",
                "optimizationDetails"
        ));

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0.2);
        generationConfig.put("maxOutputTokens", maxOutputTokens);
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseSchema", responseSchema);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", prompt.systemInstruction()))));
        body.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt.userPrompt())))));
        body.put("generationConfig", generationConfig);
        return body;
    }
}
