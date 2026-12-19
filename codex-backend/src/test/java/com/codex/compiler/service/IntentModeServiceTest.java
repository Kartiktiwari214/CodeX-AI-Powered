package com.codex.compiler.service;

import com.codex.compiler.client.Judge0Client;
import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.config.RestClientConfig;
import com.codex.compiler.dto.IntentModeRequest;
import com.codex.compiler.dto.IntentModeResponse;
import com.codex.compiler.exception.IntentModeException;
import com.codex.compiler.service.ai.GeminiProviderAdapter;
import com.codex.compiler.util.ExecutionStatusMapper;
import com.codex.compiler.util.LanguageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntentModeServiceTest {

    private CompilerProperties properties;
    private AtomicReference<String> nextAiJson;
    private IntentModeService service;

    @BeforeEach
    void setUp() {
        properties = new CompilerProperties();
        properties.getAi().setValidateSyntaxBeforeOptimize(false);
        properties.getAi().setMaxSourceBytes(4096);

        nextAiJson = new AtomicReference<>("");

        RestClient unusedRest = RestClient.builder().build();
        Judge0Client judge0Client = new Judge0Client(
                unusedRest,
                new RestClientConfig.FallbackJudge0Target(null, ""),
                properties
        );
        Judge0ClientService judge0ClientService = new Judge0ClientService(
                judge0Client,
                properties,
                new ExecutionStatusMapper()
        );
        LanguageService languageService = new LanguageService(
                judge0ClientService,
                new LanguageMapper(),
                properties
        );

        AIClientService stubAiClient = new AIClientService(
                new RestClientConfig.AiRestClientTarget(unusedRest),
                properties,
                new MockEnvironment(),
                List.of(new GeminiProviderAdapter())
        ) {
            @Override
            public String requestOptimizationJson(PromptBuilderService.BuiltPrompt prompt) {
                return nextAiJson.get();
            }
        };

        service = new IntentModeService(
                properties,
                languageService,
                judge0ClientService,
                new PromptBuilderService(),
                stubAiClient,
                new ObjectMapper()
        );
    }

    @Test
    void validatesLanguageNormalizationAndRejectsUnsupported() {
        assertEquals("cpp", service.validateAndNormalizeLanguage("C++"));
        assertEquals("java", service.validateAndNormalizeLanguage("  JAVA "));
        assertEquals("python", service.validateAndNormalizeLanguage("py"));
        assertEquals("c", service.validateAndNormalizeLanguage("c"));

        IntentModeException ex = assertThrows(IntentModeException.class,
                () -> service.validateAndNormalizeLanguage("javascript"));
        assertEquals("UNSUPPORTED_LANGUAGE", ex.getErrorCode());
    }

    @Test
    void parsesValidAiJsonResponseCleanly() {
        nextAiJson.set("""
                {
                  "status": "success",
                  "isAlreadyOptimal": false,
                  "optimizedCode": "def solve(nums):\\n    return len(set(nums)) != len(nums)\\n",
                  "originalComplexity": {"time": "O(n^2)", "space": "O(1)"},
                  "optimizedComplexity": {"time": "O(n)", "space": "O(n)"},
                  "optimizationDetails": ["Replaced nested loop with hash set lookup"],
                  "tradeOffsAndLimitations": ["Uses O(n) auxiliary space for set storage"],
                  "complexityAssumptions": "n = number of integers in nums"
                }
                """);

        IntentModeResponse res = service.optimize(
                new IntentModeRequest("python", "for i in a: pass"), "client-1");
        assertEquals("success", res.status());
        assertEquals("python", res.language());
        assertFalse(res.isAlreadyOptimal());
        assertEquals("O(n^2)", res.originalComplexity().time());
        assertEquals("O(n)", res.optimizedComplexity().time());
        assertTrue(res.optimizedCode().contains("set(nums)"));
        assertEquals(1, res.optimizationDetails().size());
    }

    @Test
    void rejectsMarkdownCodeFencesAndMalformedJson() {
        nextAiJson.set("""
                {
                  "status": "success",
                  "isAlreadyOptimal": false,
                  "optimizedCode": "```python\\nprint(1)\\n```",
                  "originalComplexity": {"time": "O(1)", "space": "O(1)"},
                  "optimizedComplexity": {"time": "O(1)", "space": "O(1)"},
                  "optimizationDetails": ["No change"]
                }
                """);

        IntentModeException fenceEx = assertThrows(IntentModeException.class,
                () -> service.optimize(new IntentModeRequest("python", "print(1)"), "client-1"));
        assertEquals("AI_INVALID_RESPONSE", fenceEx.getErrorCode());

        nextAiJson.set("{not valid json");
        IntentModeException jsonEx = assertThrows(IntentModeException.class,
                () -> service.optimize(new IntentModeRequest("python", "print(1)"), "client-1"));
        assertEquals("AI_INVALID_RESPONSE", jsonEx.getErrorCode());
    }

    @Test
    void rejectsOversizedCodeWithoutCallingAi() {
        String huge = "x".repeat(5000);
        IntentModeException ex = assertThrows(IntentModeException.class,
                () -> service.optimize(new IntentModeRequest("java", huge), "client-1"));
        assertEquals("CODE_TOO_LARGE", ex.getErrorCode());
    }

    @Test
    void enforcesPerClientRateLimit() {
        properties.getAi().setRateLimitMaxRequests(2);
        properties.getAi().setRateLimitWindowSeconds(60);
        nextAiJson.set("""
                {
                  "status": "success",
                  "isAlreadyOptimal": true,
                  "optimizedCode": "print(1)",
                  "originalComplexity": {"time": "O(1)", "space": "O(1)"},
                  "optimizedComplexity": {"time": "O(1)", "space": "O(1)"},
                  "optimizationDetails": ["Already O(1)"]
                }
                """);

        service.optimize(new IntentModeRequest("python", "print(1)"), "rate-client");
        service.optimize(new IntentModeRequest("python", "print(1)"), "rate-client");
        IntentModeException rateEx = assertThrows(IntentModeException.class,
                () -> service.optimize(new IntentModeRequest("python", "print(1)"), "rate-client"));
        assertEquals("AI_RATE_LIMITED", rateEx.getErrorCode());
    }
}
