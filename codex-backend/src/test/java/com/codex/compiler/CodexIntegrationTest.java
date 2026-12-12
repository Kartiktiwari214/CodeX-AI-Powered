package com.codex.compiler;

import com.codex.compiler.config.CompilerProperties;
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
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "compiler.judge0.base-url=http://judge0.test.local:2358",
        "compiler.judge0.fallback-enabled=false",
        "compiler.limits.max-output-bytes=1024",
        "compiler.limits.max-concurrent-submissions=5"
})
class CodexIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicBoolean JUDGE0_AVAILABLE = new AtomicBoolean(true);
    private static final AtomicBoolean JUDGE0_TIMEOUT = new AtomicBoolean(false);
    private static final AtomicBoolean PENDING_SHOULD_FINISH = new AtomicBoolean(false);
    private static final Map<String, String> STUB_RESULTS = new ConcurrentHashMap<>();

    @TestConfiguration
    static class StubJudge0RestClientConfig {

        @Bean
        @Primary
        RestClient testJudge0RestClient(RestClient.Builder builder, CompilerProperties properties) {
            ClientHttpRequestFactory factory = (URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                @Override
                protected MockClientHttpResponse executeInternal() throws IOException {
                    if (!JUDGE0_AVAILABLE.get()) {
                        throw new ConnectException("Connection refused: Judge0 stub offline");
                    }
                    if (JUDGE0_TIMEOUT.get()) {
                        throw new SocketTimeoutException("Read timed out waiting for Judge0");
                    }

                    String path = uri.getPath();
                    if (HttpMethod.GET.equals(method) && ("/languages".equals(path) || "/languages/".equals(path))) {
                        String payload = """
                                [
                                  {"id": 50, "name": "C (GCC 9.2.0)"},
                                  {"id": 54, "name": "C++ (GCC 9.2.0)"},
                                  {"id": 62, "name": "Java (OpenJDK 13.0.1)"},
                                  {"id": 71, "name": "Python (3.8.1)"},
                                  {"id": 63, "name": "JavaScript (Node.js 12.14.0)"},
                                  {"id": 51, "name": "C# (Mono 6.6.0.161)"},
                                  {"id": 68, "name": "PHP (7.4.1)"},
                                  {"id": 60, "name": "Go (1.13.5)"},
                                  {"id": 72, "name": "Ruby (2.7.0)"}
                                ]
                                """;
                        return jsonResponse(HttpStatus.OK, payload);
                    }

                    if (HttpMethod.POST.equals(method) && "/submissions".equals(path)) {
                        String body = getBodyAsString(StandardCharsets.UTF_8);
                        JsonNode node = JSON.readTree(body);
                        int langId = node.path("language_id").asInt();
                        String source = node.path("source_code").asText("");
                        String stdin = node.path("stdin").asText("");
                        String token = UUID.randomUUID().toString();
                        STUB_RESULTS.put(token, buildStubJudge0Result(token, langId, source, stdin));
                        return jsonResponse(HttpStatus.CREATED, "{\"token\":\"" + token + "\"}");
                    }

                    if (HttpMethod.GET.equals(method) && path.startsWith("/submissions/")) {
                        String token = path.substring("/submissions/".length());
                        String resultJson = STUB_RESULTS.get(token);
                        if (resultJson == null) {
                            return jsonResponse(HttpStatus.NOT_FOUND, "{\"error\":\"not found\"}");
                        }
                        if (PENDING_SHOULD_FINISH.get() && resultJson.contains("\"id\":2")) {
                            resultJson = JSON.writeValueAsString(Map.of(
                                    "token", token,
                                    "stdout", "done\n",
                                    "status", Map.of("id", 3, "description", "Accepted"),
                                    "time", "0.01",
                                    "memory", 8000
                            ));
                        }
                        return jsonResponse(HttpStatus.OK, resultJson);
                    }

                    return jsonResponse(HttpStatus.NOT_FOUND, "{\"error\":\"unknown endpoint\"}");
                }
            };

            return builder
                    .baseUrl(properties.getJudge0().getBaseUrl())
                    .requestFactory(factory)
                    .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .build();
        }

        private MockClientHttpResponse jsonResponse(HttpStatus status, String json) {
            MockClientHttpResponse response = new MockClientHttpResponse(
                    json.getBytes(StandardCharsets.UTF_8), status);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return response;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void resetStubState() {
        JUDGE0_AVAILABLE.set(true);
        JUDGE0_TIMEOUT.set(false);
        PENDING_SHOULD_FINISH.set(false);
        STUB_RESULTS.clear();
    }

    private static String buildStubJudge0Result(String token, int langId, String source, String stdin) throws IOException {
        if (source.contains("COMPILE_ERR")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "compile_output", "Main.java:3: error: ';' expected\n",
                    "status", Map.of("id", 6, "description", "Compilation Error"),
                    "time", "0.00",
                    "memory", 0
            ));
        }
        if (source.contains("RUNTIME_ERR")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "stderr", "ZeroDivisionError: division by zero\n",
                    "status", Map.of("id", 11, "description", "Runtime Error (NZEC)"),
                    "time", "0.01",
                    "memory", 9200
            ));
        }
        if (source.contains("TLE_LOOP")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "status", Map.of("id", 5, "description", "Time Limit Exceeded"),
                    "time", "5.00",
                    "memory", 12400
            ));
        }
        if (source.contains("LARGE_OUT")) {
            String large = "X".repeat(2500);
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "stdout", large,
                    "status", Map.of("id", 3, "description", "Accepted"),
                    "time", "0.03",
                    "memory", 9800
            ));
        }
        if (source.contains("POLLING_PENDING")) {
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "status", Map.of("id", 2, "description", "Processing")
            ));
        }
        if (!stdin.isBlank()) {
            String[] lines = stdin.trim().split("\\s+");
            int sum = 0;
            for (String line : lines) {
                sum += Integer.parseInt(line);
            }
            return JSON.writeValueAsString(Map.of(
                    "token", token,
                    "stdout", sum + "\n",
                    "status", Map.of("id", 3, "description", "Accepted"),
                    "time", "0.02",
                    "memory", 9400
            ));
        }

        String greeting = switch (langId) {
            case 50 -> "Hello C\n";
            case 54 -> "Hello C++\n";
            case 62 -> "Hello Java\n";
            case 71 -> "Hello Python\n";
            case 63 -> "Hello JS\n";
            default -> "Hello World\n";
        };
        return JSON.writeValueAsString(Map.of(
                "token", token,
                "stdout", greeting,
                "status", Map.of("id", 3, "description", "Accepted"),
                "time", "0.01",
                "memory", 8192
        ));
    }

    @Test
    void homePageAndStaticResourcesRenderWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("CodeX with kartik")))
                .andExpect(content().string(containsString("monaco-editor-container")))
                .andExpect(content().string(not(containsString("Logout"))))
                .andExpect(content().string(not(containsString("Sign Up"))));

        mockMvc.perform(get("/css/style.css")).andExpect(status().isOk());
        mockMvc.perform(get("/js/app.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/editor.js")).andExpect(status().isOk());
        mockMvc.perform(get("/js/compiler.js")).andExpect(status().isOk());
        mockMvc.perform(get("/images/codex-logo.svg")).andExpect(status().isOk());
    }

    @Test
    void fetchesSupportedLanguagesFromJudge0() throws Exception {
        mockMvc.perform(get("/api/languages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(9)))
                .andExpect(jsonPath("$[0].key", is("c")))
                .andExpect(jsonPath("$[3].key", is("python")))
                .andExpect(jsonPath("$[3].id", is(71)));
    }

    @Test
    void executesHelloWorldAcrossCoreLanguages() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());

        List<Map.Entry<Integer, String>> cases = List.of(
                Map.entry(50, "Hello C\n"),
                Map.entry(54, "Hello C++\n"),
                Map.entry(62, "Hello Java\n"),
                Map.entry(71, "Hello Python\n"),
                Map.entry(63, "Hello JS\n")
        );

        for (Map.Entry<Integer, String> testCase : cases) {
            String token = submitAndExtractToken(testCase.getKey(), "print('hi')", "");
            mockMvc.perform(get("/api/result/{token}", token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("Accepted")))
                    .andExpect(jsonPath("$.terminal", is(true)))
                    .andExpect(jsonPath("$.stdout", is(testCase.getValue())));
        }
    }

    @Test
    void executesWithCustomStdin() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());
        String token = submitAndExtractToken(71, "a=int(input());b=int(input());print(a+b)", "10\n20");

        mockMvc.perform(get("/api/result/{token}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Accepted")))
                .andExpect(jsonPath("$.stdout", is("30\n")));
    }

    @Test
    void handlesCompilationErrorRuntimeErrorAndTimeLimitExceeded() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());

        String ceToken = submitAndExtractToken(62, "COMPILE_ERR", "");
        mockMvc.perform(get("/api/result/{token}", ceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Compilation Error")))
                .andExpect(jsonPath("$.compile_output", containsString("';' expected")));

        String reToken = submitAndExtractToken(71, "RUNTIME_ERR", "");
        mockMvc.perform(get("/api/result/{token}", reToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Runtime Error")))
                .andExpect(jsonPath("$.stderr", containsString("ZeroDivisionError")));

        String tleToken = submitAndExtractToken(54, "TLE_LOOP", "");
        mockMvc.perform(get("/api/result/{token}", tleToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Time Limit Exceeded")));
    }

    @Test
    void rejectsInvalidLanguageIdEmptySourceNullBytesAndBadToken() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"languageId": 99999, "sourceCode": "print(1)", "stdin": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("INVALID_LANGUAGE_ID")));

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"languageId": 71, "sourceCode": "   ", "stdin": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("Validation Failed")))
                .andExpect(jsonPath("$.validationErrors.sourceCode").exists());

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"languageId\":71,\"sourceCode\":\"abc\\u0000def\",\"stdin\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("INVALID_SOURCE_CODE")));

        mockMvc.perform(get("/api/result/bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("INVALID_SUBMISSION_TOKEN")));
    }

    @Test
    void reportsJudge0UnavailableAndTimeoutGracefully() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());
        JUDGE0_AVAILABLE.set(false);

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("DEGRADED")))
                .andExpect(jsonPath("$.backend", is("UP")))
                .andExpect(jsonPath("$.judge0", is("DOWN")))
                .andExpect(jsonPath("$.engineMode", is("OFFLINE")));

        mockMvc.perform(get("/api/languages?refresh=true"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("JUDGE0_UNAVAILABLE")));

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"languageId": 71, "sourceCode": "print(1)", "stdin": ""}
                                """))
                .andExpect(status().isServiceUnavailable());

        JUDGE0_AVAILABLE.set(true);
        JUDGE0_TIMEOUT.set(true);

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"languageId": 71, "sourceCode": "print(1)", "stdin": ""}
                                """))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error", is("JUDGE0_TIMEOUT")));
    }

    @Test
    void truncatesLargeOutputAndEnforcesConcurrencyLimit() throws Exception {
        mockMvc.perform(get("/api/languages")).andExpect(status().isOk());

        String largeToken = submitAndExtractToken(71, "LARGE_OUT", "");
        mockMvc.perform(get("/api/result/{token}", largeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Accepted")))
                .andExpect(jsonPath("$.truncated", is(true)))
                .andExpect(jsonPath("$.stdout", containsString("truncated")));

        List<String> pendingTokens = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String pendingToken = submitAndExtractToken(71, "POLLING_PENDING", "");
            pendingTokens.add(pendingToken);
            mockMvc.perform(get("/api/result/{token}", pendingToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("Processing")))
                    .andExpect(jsonPath("$.terminal", is(false)));
        }

        mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"languageId": 71, "sourceCode": "print('overflow')", "stdin": ""}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error", is("TOO_MANY_CONCURRENT_SUBMISSIONS")));

        // Complete pending submissions and verify concurrency slots are released
        PENDING_SHOULD_FINISH.set(true);
        for (String pendingToken : pendingTokens) {
            mockMvc.perform(get("/api/result/{token}", pendingToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("Accepted")))
                    .andExpect(jsonPath("$.terminal", is(true)));
        }

        String recoveredToken = submitAndExtractToken(71, "print('recovered')", "");
        mockMvc.perform(get("/api/result/{token}", recoveredToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("Accepted")));
    }

    @Test
    void javascriptDoesNotContainUndefinedPollConfigVariables() throws Exception {
        mockMvc.perform(get("/js/app.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("pollIntervalMs: pollingIntervalMs")))
                .andExpect(content().string(containsString("maxPollDurationMs: pollingMaxDurationMs")));
    }

    private String submitAndExtractToken(int languageId, String sourceCode, String stdin) throws Exception {
        String payload = JSON.writeValueAsString(Map.of(
                "languageId", languageId,
                "sourceCode", sourceCode,
                "stdin", stdin
        ));
        MvcResult result = mockMvc.perform(post("/api/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();

        JsonNode root = JSON.readTree(result.getResponse().getContentAsString());
        return root.get("token").asText();
    }
}
