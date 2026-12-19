package com.codex.compiler.explaincode.provider;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.exception.LlmProviderException;
import com.codex.compiler.explaincode.prompt.PromptTemplateBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Google Gemini REST adapter for Explain Code.
 * Reads {@code CODEX_AI_API_KEY} first, then reuses {@code GEMINI_API_KEY} / {@code compiler.ai.api-key}
 * and Windows User/Machine registry fallback (without ever printing the key).
 */
@Component
public class GeminiClientAdapter implements LlmProviderClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiClientAdapter.class);

    private final ExplainCodeProperties properties;
    private final Environment environment;
    private final RestClient restClient;

    @Autowired
    public GeminiClientAdapter(
            ExplainCodeProperties properties,
            Environment environment,
            RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.environment = environment;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = restClientBuilder.clone()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /**
     * Alternate constructor allowing unit/integration tests to inject a stubbed RestClient.
     */
    public GeminiClientAdapter(
            ExplainCodeProperties properties,
            Environment environment,
            RestClient customRestClient) {
        this.properties = properties;
        this.environment = environment;
        this.restClient = customRestClient;
    }

    @PostConstruct
    void logInitStatus() {
        String model = resolveModel();
        boolean configured = StringUtils.hasText(resolveApiKey());
        log.info("Explain Code Gemini adapter initialized: model={}, apiKeyConfigured={}", model, configured);
    }

    @Override
    public String providerName() {
        return "gemini";
    }

    @Override
    public LlmRawResult generateExplanation(PromptTemplateBuilder.BuiltExplainPrompt prompt) {
        String apiKey = resolveApiKey();
        if (!StringUtils.hasText(apiKey)) {
            throw new LlmProviderException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_NOT_CONFIGURED",
                    "Explain Code AI is not configured: set CODEX_AI_API_KEY (or GEMINI_API_KEY) on the backend server.");
        }

        String baseUrl = properties.getGeminiBaseUrl().trim().replaceAll("/+$", "");
        String model = resolveModel();
        String url = String.format("%s/v1beta/models/%s:generateContent", baseUrl, model);

        Map<String, Object> body = buildRequestBody(prompt, properties.getMaxOutputTokens());
        JsonNode response = restClient.post()
                .uri(url)
                .header("x-goog-api-key", apiKey)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini returned an empty response body.");
        }

        JsonNode candidates = response.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini did not return any explanation candidates.");
        }

        JsonNode parts = candidates.get(0).path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini candidate did not include text parts.");
        }

        StringBuilder sb = new StringBuilder();
        for (JsonNode part : parts) {
            if (part.hasNonNull("text")) {
                sb.append(part.get("text").asText());
            }
        }
        String text = sb.toString().trim();
        if (!StringUtils.hasText(text)) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_EMPTY_RESPONSE",
                    "Gemini returned blank explanation content.");
        }

        Integer tokensUsed = response.path("usageMetadata").has("totalTokenCount")
                ? response.path("usageMetadata").get("totalTokenCount").asInt()
                : null;
        String modelVersion = response.path("modelVersion").isTextual()
                ? response.get("modelVersion").asText()
                : model;

        return new LlmRawResult(text, modelVersion, tokensUsed);
    }

    private String resolveModel() {
        String envModel = environment.getProperty("CODEX_AI_MODEL");
        if (StringUtils.hasText(envModel)) {
            return envModel.trim();
        }
        return StringUtils.hasText(properties.getGeminiModel())
                ? properties.getGeminiModel().trim()
                : "gemini-3.5-flash-lite";
    }

    private String resolveApiKey() {
        for (String name : List.of("CODEX_AI_API_KEY", "GEMINI_API_KEY", "compiler.ai.api-key", "AI_API_KEY")) {
            String value = environment.getProperty(name);
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        if (properties.isWindowsRegistryFallback()
                && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            for (String varName : List.of("CODEX_AI_API_KEY", "GEMINI_API_KEY")) {
                String regValue = readWindowsRegistryEnv(varName);
                if (StringUtils.hasText(regValue)) {
                    return regValue.trim();
                }
            }
        }
        return "";
    }

    private String readWindowsRegistryEnv(String varName) {
        for (String hive : List.of(
                "HKCU\\Environment",
                "HKLM\\SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment")) {
            try {
                Process p = new ProcessBuilder("reg.exe", "query", hive, "/v", varName)
                        .redirectErrorStream(true)
                        .start();
                boolean finished = p.waitFor(2, TimeUnit.SECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    continue;
                }
                if (p.exitValue() != 0) {
                    continue;
                }
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith(varName)) {
                            int regIdx = trimmed.indexOf("REG_");
                            if (regIdx > 0) {
                                int afterType = trimmed.indexOf(' ', regIdx);
                                if (afterType > 0) {
                                    String val = trimmed.substring(afterType).trim();
                                    if (StringUtils.hasText(val)) {
                                        return val;
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Best-effort registry lookup
            }
        }
        return "";
    }

    private Map<String, Object> buildRequestBody(PromptTemplateBuilder.BuiltExplainPrompt prompt, int maxOutputTokens) {
        Map<String, Object> sectionSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "title", Map.of("type", "STRING"),
                        "lineRange", Map.of("type", "STRING"),
                        "explanation", Map.of("type", "STRING")
                ),
                "required", List.of("title", "lineRange", "explanation")
        );

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("summary", Map.of("type", "STRING"));
        props.put("blockExplanations", Map.of("type", "ARRAY", "items", sectionSchema));
        props.put("lineByLineExplanations", Map.of("type", "ARRAY", "items", sectionSchema));
        props.put("keyConcepts", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        props.put("potentialIssues", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        props.put("timeComplexity", Map.of("type", "STRING"));
        props.put("spaceComplexity", Map.of("type", "STRING"));
        props.put("interviewQuestions", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));

        Map<String, Object> responseSchema = new LinkedHashMap<>();
        responseSchema.put("type", "OBJECT");
        responseSchema.put("properties", props);
        responseSchema.put("required", List.of(
                "summary",
                "blockExplanations",
                "lineByLineExplanations",
                "keyConcepts",
                "potentialIssues",
                "timeComplexity",
                "spaceComplexity",
                "interviewQuestions"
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
