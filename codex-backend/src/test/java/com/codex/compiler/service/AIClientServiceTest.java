package com.codex.compiler.service;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.config.RestClientConfig;
import com.codex.compiler.exception.IntentModeException;
import com.codex.compiler.service.ai.GeminiProviderAdapter;
import com.codex.compiler.service.ai.OpenAiProviderAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AIClientServiceTest {

    @Test
    void retriesTransient503ThenSucceedsWithGeminiHeader() {
        AtomicInteger calls = new AtomicInteger(0);
        RestClient stubClient = RestClient.builder()
                .requestFactory((URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                    @Override
                    protected MockClientHttpResponse executeInternal() throws IOException {
                        int n = calls.incrementAndGet();
                        assertEquals("test-secret-key", getHeaders().getFirst("x-goog-api-key"));
                        assertTrue(uri.toString().contains("/v1beta/models/gemini-3.5-flash-lite:generateContent"));
                        if (n == 1) {
                            return jsonResp(HttpStatus.SERVICE_UNAVAILABLE, "{\"error\":\"busy\"}");
                        }
                        String okJson = """
                                {"candidates":[{"content":{"parts":[{"text":"{\\"status\\":\\"success\\"}"}]}}]}
                                """;
                        return jsonResp(HttpStatus.OK, okJson);
                    }
                })
                .build();

        CompilerProperties props = new CompilerProperties();
        props.getAi().setProvider("gemini");
        props.getAi().setApiKey("test-secret-key");
        props.getAi().setMaxRetries(2);

        AIClientService service = new AIClientService(
                new RestClientConfig.AiRestClientTarget(stubClient),
                props,
                new MockEnvironment(),
                List.of(new GeminiProviderAdapter(), new OpenAiProviderAdapter())
        );

        String result = service.requestOptimizationJson(new PromptBuilderService.BuiltPrompt("sys", "usr"));
        assertEquals("{\"status\":\"success\"}", result);
        assertEquals(2, calls.get());
    }

    @Test
    void doesNotRetryInvalid400BadRequest() {
        AtomicInteger calls = new AtomicInteger(0);
        RestClient stubClient = RestClient.builder()
                .requestFactory((URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                    @Override
                    protected MockClientHttpResponse executeInternal() throws IOException {
                        calls.incrementAndGet();
                        assertEquals("Bearer openai-secret", getHeaders().getFirst("Authorization"));
                        return jsonResp(HttpStatus.BAD_REQUEST, "{\"error\":\"bad request\"}");
                    }
                })
                .build();

        CompilerProperties props = new CompilerProperties();
        props.getAi().setProvider("openai");
        props.getAi().setApiKey("openai-secret");
        props.getAi().setMaxRetries(2);

        AIClientService service = new AIClientService(
                new RestClientConfig.AiRestClientTarget(stubClient),
                props,
                new MockEnvironment(),
                List.of(new GeminiProviderAdapter(), new OpenAiProviderAdapter())
        );

        IntentModeException ex = assertThrows(IntentModeException.class,
                () -> service.requestOptimizationJson(new PromptBuilderService.BuiltPrompt("sys", "usr")));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
        assertEquals("AI_BAD_REQUEST", ex.getErrorCode());
        assertEquals(1, calls.get());
    }

    @Test
    void handlesMissingApiKeyAndTimeoutsCleanly() {
        CompilerProperties props = new CompilerProperties();
        props.getAi().setProvider("gemini");
        props.getAi().setApiKey("");
        props.getAi().setWindowsRegistryFallback(false);

        RestClient unused = RestClient.builder().build();
        AIClientService unconfigured = new AIClientService(
                new RestClientConfig.AiRestClientTarget(unused),
                props,
                new MockEnvironment(),
                List.of(new GeminiProviderAdapter(), new OpenAiProviderAdapter())
        );

        IntentModeException missingEx = assertThrows(IntentModeException.class,
                () -> unconfigured.requestOptimizationJson(new PromptBuilderService.BuiltPrompt("s", "u")));
        assertEquals("AI_NOT_CONFIGURED", missingEx.getErrorCode());

        // Timeout case
        props.getAi().setApiKey("k");
        props.getAi().setMaxRetries(1);
        RestClient timeoutClient = RestClient.builder()
                .requestFactory((URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                    @Override
                    protected MockClientHttpResponse executeInternal() throws IOException {
                        throw new SocketTimeoutException("Read timed out");
                    }
                })
                .build();

        AIClientService timeoutService = new AIClientService(
                new RestClientConfig.AiRestClientTarget(timeoutClient),
                props,
                new MockEnvironment(),
                List.of(new GeminiProviderAdapter(), new OpenAiProviderAdapter())
        );

        IntentModeException timeoutEx = assertThrows(IntentModeException.class,
                () -> timeoutService.requestOptimizationJson(new PromptBuilderService.BuiltPrompt("s", "u")));
        assertNotNull(timeoutEx);
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutEx.getHttpStatus());
        assertEquals("AI_TIMEOUT", timeoutEx.getErrorCode());
    }

    @Test
    void resolvesPrimaryGeminiEnvVarAndMapsInvalidGeminiKeyToAuthError() {
        AtomicInteger calls = new AtomicInteger(0);
        RestClient stubClient = RestClient.builder()
                .requestFactory((URI uri, HttpMethod method) -> new MockClientHttpRequest(method, uri) {
                    @Override
                    protected MockClientHttpResponse executeInternal() throws IOException {
                        calls.incrementAndGet();
                        assertEquals("env-gemini-primary", getHeaders().getFirst("x-goog-api-key"));
                        String invalidKeyJson = """
                                {"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}
                                """;
                        return jsonResp(HttpStatus.BAD_REQUEST, invalidKeyJson);
                    }
                })
                .build();

        CompilerProperties props = new CompilerProperties();
        props.getAi().setProvider("gemini");
        props.getAi().setApiKey("fallback-codex-key");
        props.getAi().setMaxRetries(2);

        MockEnvironment env = new MockEnvironment().withProperty("GEMINI_API_KEY", "env-gemini-primary");
        AIClientService service = new AIClientService(
                new RestClientConfig.AiRestClientTarget(stubClient),
                props,
                env,
                List.of(new GeminiProviderAdapter(), new OpenAiProviderAdapter())
        );

        IntentModeException ex = assertThrows(IntentModeException.class,
                () -> service.requestOptimizationJson(new PromptBuilderService.BuiltPrompt("s", "u")));
        assertEquals("AI_AUTH_ERROR", ex.getErrorCode());
        assertEquals(HttpStatus.BAD_GATEWAY, ex.getHttpStatus());
        assertEquals(1, calls.get());
    }

    private MockClientHttpResponse jsonResp(HttpStatus status, String body) {
        MockClientHttpResponse response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }
}
