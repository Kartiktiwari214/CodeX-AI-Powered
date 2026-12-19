package com.codex.compiler;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.config.RestClientConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "compiler.judge0.base-url=http://judge0.intent.local:2358",
        "compiler.judge0.fallback-enabled=false",
        "compiler.ai.provider=gemini",
        "compiler.ai.api-key=test-gemini-key",
        "compiler.ai.max-source-bytes=2048",
        "compiler.ai.max-retries=1",
        "compiler.ai.validate-syntax-before-optimize=true",
        "compiler.ai.rate-limit-window-seconds=60",
        "compiler.ai.rate-limit-max-requests=20"
})
class IntentModeIntegrationTest {

    private enum AiStubBehavior {
        SUCCESS,
        ALREADY_OPTIMAL,
        MALFORMED_JSON,
        MARKDOWN_FENCES,
        TRANSIENT_503_THEN_OK,
        TIMEOUT,
        NETWORK_ERROR
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, String> STUB_JUDGE0_RESULTS = new ConcurrentHashMap<>();
    private static final AtomicReference<AiStubBehavior> AI_BEHAVIOR = new AtomicReference<>(AiStubBehavior.SUCCESS);
    private static final AtomicInteger AI_CALL_COUNT = new AtomicInteger(0);

    @TestConfiguration
    static class StubClientsConfig {

        @Bean
        @Primary
        RestClient intentTestJudge0RestClient(RestClient.Builder builder, CompilerProperties properties) {
            ClientHttpRequestFactory factory = (URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                @Override
                protected MockClientHttpResponse executeInternal() throws IOException {
                    String path = uri.getPath();
                    if (HttpMethod.GET.equals(method) && path.startsWith("/languages")) {
                        String langs = """
                                [
                                  {"id": 50, "name": "C (GCC 9.2.0)"},
                                  {"id": 54, "name": "C++ (GCC 9.2.0)"},
                                  {"id": 62, "name": "Java (OpenJDK 13.0.1)"},
                                  {"id": 71, "name": "Python (3.8.1)"}
                                ]
                                """;
                        return jsonResponse(HttpStatus.OK, langs);
                    }
                    if (HttpMethod.POST.equals(method) && "/submissions".equals(path)) {
                        JsonNode node = JSON.readTree(getBodyAsString(StandardCharsets.UTF_8));
                        int langId = node.path("language_id").asInt();
                        String src = node.path("source_code").asText("");
                        String token = UUID.randomUUID().toString();
                        STUB_JUDGE0_RESULTS.put(token, buildJudge0CheckResult(token, langId, src));
                        return jsonResponse(HttpStatus.CREATED, "{\"token\":\"" + token + "\"}");
                    }
                    if (HttpMethod.GET.equals(method) && path.startsWith("/submissions/")) {
                        String token = path.substring("/submissions/".length());
                        String res = STUB_JUDGE0_RESULTS.get(token);
                        return res == null
                                ? jsonResponse(HttpStatus.NOT_FOUND, "{\"error\":\"not found\"}")
                                : jsonResponse(HttpStatus.OK, res);
                    }
                    return jsonResponse(HttpStatus.NOT_FOUND, "{}");
                }
            };

            return builder
                    .baseUrl(properties.getJudge0().getBaseUrl())
                    .requestFactory(factory)
                    .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .build();
        }

        @Bean
        @Primary
        RestClientConfig.AiRestClientTarget intentTestAiRestClientTarget(RestClient.Builder builder) {
            ClientHttpRequestFactory factory = (URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                @Override
                protected MockClientHttpResponse executeInternal() throws IOException {
                    int attempt = AI_CALL_COUNT.incrementAndGet();
                    AiStubBehavior mode = AI_BEHAVIOR.get();

                    if (mode == AiStubBehavior.TIMEOUT) {
                        throw new SocketTimeoutException("Read timed out from AI stub");
                    }
                    if (mode == AiStubBehavior.NETWORK_ERROR) {
                        throw new ConnectException("Connection refused to AI host");
                    }
                    if (mode == AiStubBehavior.TRANSIENT_503_THEN_OK && attempt == 1) {
                        return jsonResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"error\":\"overloaded\"}");
                    }
                    if (mode == AiStubBehavior.MALFORMED_JSON) {
                        return wrapGeminiResponse("{not valid json");
                    }
                    if (mode == AiStubBehavior.MARKDOWN_FENCES) {
                        return wrapGeminiResponse(JSON.writeValueAsString(Map.of(
                                "status", "success",
                                "isAlreadyOptimal", false,
                                "optimizedCode", "```java\npublic class Main {}\n```",
                                "originalComplexity", Map.of("time", "O(n^2)", "space", "O(1)"),
                                "optimizedComplexity", Map.of("time", "O(n)", "space", "O(n)"),
                                "optimizationDetails", java.util.List.of("Attempted optimization")
                        )));
                    }

                    String body = getBodyAsString(StandardCharsets.UTF_8);
                    String targetLang = body.contains("Target Language: Python") ? "python"
                            : body.contains("Target Language: C++") ? "cpp"
                            : body.contains("Target Language: C\n") ? "c"
                            : "java";

                    if (mode == AiStubBehavior.ALREADY_OPTIMAL) {
                        return wrapGeminiResponse(JSON.writeValueAsString(Map.of(
                                "status", "success",
                                "isAlreadyOptimal", true,
                                "optimizedCode", "print(42)",
                                "originalComplexity", Map.of("time", "O(1)", "space", "O(1)"),
                                "optimizedComplexity", Map.of("time", "O(1)", "space", "O(1)"),
                                "optimizationDetails", java.util.List.of("Constant-time arithmetic is already optimal")
                        )));
                    }

                    String optimizedCode = switch (targetLang) {
                        case "python" -> "def has_dup(arr):\n    return len(set(arr)) < len(arr)\n";
                        case "c" -> "#include <stdio.h>\nint main(void){ printf(\"1\\n\"); return 0; }\n";
                        case "cpp" -> "#include <iostream>\n#include <unordered_set>\nint main(){ std::cout << 1; return 0; }\n";
                        default -> "import java.util.*;\npublic class Main {\n  public static void main(String[] args){ System.out.println(1); }\n}\n";
                    };

                    String innerJson = JSON.writeValueAsString(Map.of(
                            "status", "success",
                            "isAlreadyOptimal", false,
                            "optimizedCode", optimizedCode,
                            "originalComplexity", Map.of("time", "O(n^2)", "space", "O(1)"),
                            "optimizedComplexity", Map.of("time", "O(n)", "space", "O(n)"),
                            "optimizationDetails", java.util.List.of(
                                    "Replaced quadratic inner loop with hash-based lookup",
                                    "Reduced worst-case time from O(n^2) to O(n)"
                            ),
                            "tradeOffsAndLimitations", java.util.List.of(
                                    "Auxiliary space increased from O(1) to O(n) for hash table storage"
                            ),
                            "complexityAssumptions", "n = input element count"
                    ));
                    return wrapGeminiResponse(innerJson);
                }
            };

            RestClient client = builder
                    .requestFactory(factory)
                    .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .build();
            return new RestClientConfig.AiRestClientTarget(client);
        }

        private static MockClientHttpResponse wrapGeminiResponse(String textJson) throws IOException {
            String envelope = JSON.writeValueAsString(Map.of(
                    "candidates", java.util.List.of(
                            Map.of("content", Map.of("parts", java.util.List.of(Map.of("text", textJson))))
                    )
            ));
            return jsonResponse(HttpStatus.OK, envelope);
        }

        private static MockClientHttpResponse jsonResponse(HttpStatus status, String json) {
            MockClientHttpResponse response = new MockClientHttpResponse(json.getBytes(StandardCharsets.UTF_8), status);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return response;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void resetState() {
        STUB_JUDGE0_RESULTS.clear();
        AI_BEHAVIOR.set(AiStubBehavior.SUCCESS);
        AI_CALL_COUNT.set(0);
    }

    private static String buildJudge0CheckResult(String token, int langId, String src) throws IOException {
        if (src.contains("SYNTAX_BROKEN_JAVA")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "compile_output", "Main.java:2: error: ';' expected",
                    "status", Map.of("id", 6, "description", "Compilation Error")
            ));
        }
        if (langId == 71 && src.contains("SYNTAX_BROKEN_PY")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "stderr", "File \"script.py\", line 1\nSyntaxError: invalid syntax",
                    "status", Map.of("id", 11, "description", "Runtime Error (NZEC)")
            ));
        }
        if (src.contains("NEEDS_STDIN")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "stderr", "EOFError: EOF when reading a line",
                    "status", Map.of("id", 11, "description", "Runtime Error (NZEC)")
            ));
        }
        return JSON.writeValueAsString(Map.of(
                "token", token,
                "stdout", "ok\n",
                "status", Map.of("id", 3, "description", "Accepted")
        ));
    }

    @Test
    void homePageIncludesIntentModeAssets() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("intent-mode-btn")))
                .andExpect(content().string(containsString("intent-mode-panel")))
                .andExpect(content().string(containsString("/js/intent-mode.js")));

        mockMvc.perform(get("/js/intent-mode.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("CodeXIntentMode")));
    }

    @Test
    void optimizesAllFourSupportedLanguages() throws Exception {
        for (String lang : java.util.List.of("java", "c", "cpp", "python")) {
            mockMvc.perform(post("/api/ai/intent-optimize")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Map.of(
                                    "language", lang,
                                    "code", "// valid sample code"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("success")))
                    .andExpect(jsonPath("$.language", is(lang)))
                    .andExpect(jsonPath("$.isAlreadyOptimal", is(false)))
                    .andExpect(jsonPath("$.optimizedCode").isNotEmpty())
                    .andExpect(jsonPath("$.originalComplexity.time", is("O(n^2)")))
                    .andExpect(jsonPath("$.originalComplexity.space", is("O(1)")))
                    .andExpect(jsonPath("$.optimizedComplexity.time", is("O(n)")))
                    .andExpect(jsonPath("$.optimizedComplexity.space", is("O(n)")))
                    .andExpect(jsonPath("$.optimizationDetails[0]").isNotEmpty());
        }
    }

    @Test
    void handlesAlreadyOptimalAndTransientRetryRecovery() throws Exception {
        AI_BEHAVIOR.set(AiStubBehavior.ALREADY_OPTIMAL);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of(
                                "language", "python",
                                "code", "print(42)"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isAlreadyOptimal", is(true)))
                .andExpect(jsonPath("$.optimizedComplexity.time", is("O(1)")));

        AI_CALL_COUNT.set(0);
        AI_BEHAVIOR.set(AiStubBehavior.TRANSIENT_503_THEN_OK);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of(
                                "language", "java",
                                "code", "public class Main { public static void main(String[] a){} }"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("success")));
    }

    @Test
    void validatesEmptyCodeUnsupportedLanguageOversizeAndSyntaxErrors() throws Exception {
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "   "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.code", containsString("Please write code before using Intent Mode.")));

        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "ruby", "code", "puts 1"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("UNSUPPORTED_LANGUAGE")));

        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "python", "code", "a".repeat(3000)))))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error", is("CODE_TOO_LARGE")));

        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "SYNTAX_BROKEN_JAVA"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error", is("SYNTAX_ERROR")));

        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "python", "code", "SYNTAX_BROKEN_PY"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error", is("SYNTAX_ERROR")));

        // Runtime input failure (EOFError) must NOT be misclassified as syntax error
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "python", "code", "NEEDS_STDIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tradeOffsAndLimitations[1]", containsString("runtime input")));
    }

    @Test
    void handlesInvalidAiJsonMarkdownTimeoutAndNetworkFailures() throws Exception {
        AI_BEHAVIOR.set(AiStubBehavior.MALFORMED_JSON);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "class Main{}"))))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", is("AI_INVALID_RESPONSE")));

        AI_BEHAVIOR.set(AiStubBehavior.MARKDOWN_FENCES);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "class Main{}"))))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", is("AI_INVALID_RESPONSE")));

        AI_BEHAVIOR.set(AiStubBehavior.TIMEOUT);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "class Main{}"))))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error", is("AI_TIMEOUT")));

        AI_BEHAVIOR.set(AiStubBehavior.NETWORK_ERROR);
        mockMvc.perform(post("/api/ai/intent-optimize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("language", "java", "code", "class Main{}"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("AI_UNREACHABLE")));
    }
}
