package com.codex.compiler.explaincode;

import com.codex.compiler.explaincode.exception.LlmProviderException;
import com.codex.compiler.explaincode.exception.LlmTimeoutException;
import com.codex.compiler.explaincode.prompt.PromptTemplateBuilder;
import com.codex.compiler.explaincode.provider.LlmProviderClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "codex.explaincode.l2-file-cache-enabled=false",
        "codex.explaincode.max-retries=0",
        "codex.explaincode.rate-limit-window-seconds=60",
        "codex.explaincode.rate-limit-max-requests=5",
        "codex.explaincode.circuit-breaker-failure-threshold=20"
})
class ExplainCodeIntegrationTest {

    private enum StubMode {
        OK,
        MISSING_KEY,
        TIMEOUT,
        PROVIDER_500,
        MALFORMED_JSON
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicReference<StubMode> MODE = new AtomicReference<>(StubMode.OK);
    private static final AtomicInteger CALLS = new AtomicInteger(0);

    @TestConfiguration
    static class StubLlmConfig {
        @Bean
        @Primary
        LlmProviderClient stubExplainLlmProvider() {
            return new LlmProviderClient() {
                @Override
                public String providerName() {
                    return "stub-gemini";
                }

                @Override
                public LlmRawResult generateExplanation(PromptTemplateBuilder.BuiltExplainPrompt prompt) {
                    CALLS.incrementAndGet();
                    return switch (MODE.get()) {
                        case MISSING_KEY -> throw new LlmProviderException(
                                HttpStatus.SERVICE_UNAVAILABLE, "AI_NOT_CONFIGURED",
                                "Explain Code AI is not configured: set CODEX_AI_API_KEY (or GEMINI_API_KEY).");
                        case TIMEOUT -> throw new LlmTimeoutException("Gemini request timed out.", null);
                        case PROVIDER_500 -> throw new LlmProviderException(
                                HttpStatus.BAD_GATEWAY, "AI_PROVIDER_ERROR", "Gemini API returned HTTP 500.");
                        case MALFORMED_JSON -> new LlmRawResult("{not valid json", "stub-model", 10);
                        case OK -> new LlmRawResult("""
                                {
                                  "summary": "This program demonstrates basic logic clearly.",
                                  "blockExplanations": [
                                    {"title": "Main Block", "lineRange": "1", "explanation": "Executes the statement."}
                                  ],
                                  "lineByLineExplanations": [],
                                  "keyConcepts": ["Syntax", "Output"],
                                  "potentialIssues": [],
                                  "timeComplexity": "O(1)",
                                  "spaceComplexity": "O(1)",
                                  "interviewQuestions": ["What does this program output?"]
                                }
                                """, "stub-gemini", 90);
                    };
                }
            };
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void reset() {
        MODE.set(StubMode.OK);
        CALLS.set(0);
    }

    @Test
    void homePageIncludesExplainCodeUiAssets() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("explain-code-btn")))
                .andExpect(content().string(containsString("explain-mode-panel")))
                .andExpect(content().string(containsString("/js/explain-code.js")));

        mockMvc.perform(get("/js/explain-code.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("CodeXExplainCode")));
    }

    @Test
    void explainsMultipleLanguagesAndCachesIdenticalRequests() throws Exception {
        for (String lang : List.of("JAVA", "PYTHON", "JAVASCRIPT", "C", "SQL")) {
            mockMvc.perform(post("/api/v1/code/explain")
                            .header("X-Forwarded-For", "192.0.2.10")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Map.of(
                                    "code", "sample_for_" + lang,
                                    "language", lang,
                                    "difficultyLevel", "SIMPLE",
                                    "responseLanguage", "ENGLISH",
                                    "forceRefresh", false
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.explanationId").isNotEmpty())
                    .andExpect(jsonPath("$.language", is(lang)))
                    .andExpect(jsonPath("$.summary").isNotEmpty())
                    .andExpect(jsonPath("$.blockExplanations[0].title", is("Main Block")))
                    .andExpect(jsonPath("$.keyConcepts[0]", is("Syntax")))
                    .andExpect(jsonPath("$.cacheHit", is(false)));
        }
        assertEquals(5, CALLS.get());

        // Repeat identical JAVA request -> cacheHit=true, CALLS unchanged
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of(
                                "code", "sample_for_JAVA",
                                "language", "JAVA",
                                "difficultyLevel", "SIMPLE",
                                "responseLanguage", "ENGLISH",
                                "forceRefresh", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cacheHit", is(true)));
        assertEquals(5, CALLS.get());
    }

    @Test
    void handlesValidationOversizeErrorsTimeoutsAndRateLimits() throws Exception {
        // Blank code -> 400
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.20")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "   ", "language", "JAVA"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("VALIDATION_FAILED")));

        // Oversize -> 413
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.20")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "x".repeat(10001), "language", "JAVA"))))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error", is("CODE_TOO_LARGE")));

        // Missing API key -> 503
        MODE.set(StubMode.MISSING_KEY);
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.21")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "missing_key_code", "language", "JAVA"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("AI_NOT_CONFIGURED")));

        // Timeout -> 504
        MODE.set(StubMode.TIMEOUT);
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.22")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "timeout_code", "language", "JAVA"))))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error", is("LLM_TIMEOUT")));

        // Provider 500 -> 502
        MODE.set(StubMode.PROVIDER_500);
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.23")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "err500_code", "language", "JAVA"))))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", is("AI_PROVIDER_ERROR")));

        // Malformed AI JSON -> 502
        MODE.set(StubMode.MALFORMED_JSON);
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.24")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "badjson_code", "language", "JAVA"))))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", is("AI_INVALID_RESPONSE")));

        // Rate limit exceeded (max 5 uncached requests per IP)
        MODE.set(StubMode.OK);
        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/api/v1/code/explain")
                            .header("X-Forwarded-For", "192.0.2.99")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Map.of("code", "rl_" + i, "language", "PYTHON"))))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/v1/code/explain")
                        .header("X-Forwarded-For", "192.0.2.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("code", "rl_6", "language", "PYTHON"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error", is("RATE_LIMIT_EXCEEDED")));
    }
}
