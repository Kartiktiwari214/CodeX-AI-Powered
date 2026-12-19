package com.codex.compiler.service.ai;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.exception.IntentModeException;
import com.codex.compiler.service.PromptBuilderService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI Chat Completions API adapter requesting JSON object output.
 */
@Component
public class OpenAiProviderAdapter implements AiProviderAdapter {

    private static final String DEFAULT_BASE_URL = "https://api.openai.com";
    private static final String DEFAULT_MODEL = "gpt-4o-mini";

    @Override
    public String providerKey() {
        return "openai";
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

        String url = baseUrl + "/v1/chat/completions";

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("max_tokens", aiConfig.getMaxOutputTokens());
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", prompt.systemInstruction()),
                Map.of("role", "user", "content", prompt.userPrompt())
        ));

        JsonNode response = restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + resolvedApiKey)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "OpenAI returned an empty HTTP body.");
        }

        JsonNode choices = response.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "OpenAI did not return any choices.");
        }

        String content = choices.get(0).path("message").path("content").asText("").trim();
        if (!StringUtils.hasText(content)) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "OpenAI returned blank message content.");
        }
        return content;
    }
}
