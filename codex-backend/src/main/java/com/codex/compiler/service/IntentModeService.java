package com.codex.compiler.service;

import com.codex.compiler.client.Judge0Client;
import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.dto.ComplexityDetails;
import com.codex.compiler.dto.ExecutionResultResponse;
import com.codex.compiler.dto.IntentModeRequest;
import com.codex.compiler.dto.IntentModeResponse;
import com.codex.compiler.dto.LanguageResponse;
import com.codex.compiler.exception.IntentModeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates request validation, rate limiting, optional Judge0 syntax pre-checking,
 * AI prompt generation, strict JSON validation, and response construction for Intent Mode.
 */
@Service
public class IntentModeService {

    private static final Logger log = LoggerFactory.getLogger(IntentModeService.class);

    private static final Set<String> SUPPORTED_LANGUAGES = Set.of("java", "c", "cpp", "python");

    private final CompilerProperties properties;
    private final LanguageService languageService;
    private final Judge0ClientService judge0ClientService;
    private final PromptBuilderService promptBuilderService;
    private final AIClientService aiClientService;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<String, Deque<Instant>> rateLimitWindows = new ConcurrentHashMap<>();

    public IntentModeService(
            CompilerProperties properties,
            LanguageService languageService,
            Judge0ClientService judge0ClientService,
            PromptBuilderService promptBuilderService,
            AIClientService aiClientService,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.languageService = languageService;
        this.judge0ClientService = judge0ClientService;
        this.promptBuilderService = promptBuilderService;
        this.aiClientService = aiClientService;
        this.objectMapper = objectMapper;
    }

    public IntentModeResponse optimize(IntentModeRequest request, String clientKey) {
        String normalizedLanguage = validateAndNormalizeLanguage(request.getLanguage());
        String sourceCode = validateSourceCode(request.getCode());
        enforceRateLimit(clientKey);

        SyntaxCheckOutcome syntaxOutcome = runOptionalSyntaxPreCheck(normalizedLanguage, sourceCode);
        if (syntaxOutcome.syntaxErrorMessage() != null) {
            throw new IntentModeException(HttpStatus.UNPROCESSABLE_ENTITY, "SYNTAX_ERROR",
                    syntaxOutcome.syntaxErrorMessage());
        }

        PromptBuilderService.BuiltPrompt prompt = promptBuilderService.buildOptimizationPrompt(
                normalizedLanguage,
                sourceCode,
                syntaxOutcome.limitationNote()
        );

        String rawAiResponse = aiClientService.requestOptimizationJson(prompt);
        return parseAndValidateResponse(rawAiResponse, normalizedLanguage, syntaxOutcome.limitationNote());
    }

    String validateAndNormalizeLanguage(String rawLanguage) {
        if (!StringUtils.hasText(rawLanguage)) {
            throw new IntentModeException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_LANGUAGE",
                    "Programming language must be specified (supported: Java, C, C++, Python).");
        }
        String candidate = rawLanguage.trim().toLowerCase(Locale.ROOT);
        String normalized = switch (candidate) {
            case "c++" -> "cpp";
            case "py" -> "python";
            default -> candidate;
        };
        if (!SUPPORTED_LANGUAGES.contains(normalized)) {
            throw new IntentModeException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_LANGUAGE",
                    "Intent Mode supports Java, C, C++, and Python only. Unsupported language: " + rawLanguage.trim());
        }
        return normalized;
    }

    private String validateSourceCode(String code) {
        if (!StringUtils.hasText(code)) {
            throw new IntentModeException(HttpStatus.BAD_REQUEST, "EMPTY_CODE",
                    "Please write code before using Intent Mode.");
        }
        if (code.indexOf('\u0000') >= 0) {
            throw new IntentModeException(HttpStatus.BAD_REQUEST, "INVALID_SOURCE_CODE",
                    "Source code contains disallowed null byte characters.");
        }
        int byteCount = code.getBytes(StandardCharsets.UTF_8).length;
        int limitBytes = properties.getAi().getMaxSourceBytes();
        if (byteCount > limitBytes) {
            throw new IntentModeException(HttpStatus.PAYLOAD_TOO_LARGE, "CODE_TOO_LARGE",
                    "Source code size (" + byteCount + " bytes) exceeds Intent Mode limit of " + limitBytes + " bytes.");
        }
        return code;
    }

    private void enforceRateLimit(String rawClientKey) {
        String key = StringUtils.hasText(rawClientKey) ? rawClientKey.trim() : "local";
        Instant now = Instant.now();
        int windowSeconds = properties.getAi().getRateLimitWindowSeconds();
        int maxRequests = properties.getAi().getRateLimitMaxRequests();
        Instant cutoff = now.minusSeconds(windowSeconds);

        Deque<Instant> timestamps = rateLimitWindows.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.removeFirst();
            }
            if (timestamps.size() >= maxRequests) {
                throw new IntentModeException(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMITED",
                        "Too many Intent Mode optimization requests. Please wait a moment before retrying.");
            }
            timestamps.addLast(now);
        }

        cleanupStaleRateLimitEntries(cutoff);
    }

    private void cleanupStaleRateLimitEntries(Instant cutoff) {
        if (rateLimitWindows.size() < 256) {
            return;
        }
        Iterator<Map.Entry<String, Deque<Instant>>> it = rateLimitWindows.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Instant> q = it.next().getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) {
                    q.removeFirst();
                }
                if (q.isEmpty()) {
                    it.remove();
                }
            }
        }
    }

    private record SyntaxCheckOutcome(String syntaxErrorMessage, String limitationNote) {
    }

    private SyntaxCheckOutcome runOptionalSyntaxPreCheck(String normalizedLanguage, String sourceCode) {
        if (!properties.getAi().isValidateSyntaxBeforeOptimize()) {
            return new SyntaxCheckOutcome(null, null);
        }

        try {
            List<LanguageResponse> languages = languageService.getSupportedLanguages(false);
            Optional<LanguageResponse> matched = languages.stream()
                    .filter(lang -> normalizedLanguage.equalsIgnoreCase(lang.key()))
                    .findFirst();
            if (matched.isEmpty()) {
                return new SyntaxCheckOutcome(null, null);
            }

            Optional<LanguageService.ResolvedLanguage> resolved =
                    languageService.resolveLanguageForExecution(matched.get().id());
            if (resolved.isEmpty()) {
                return new SyntaxCheckOutcome(null, null);
            }

            Judge0Client.SubmissionCreateResult submission = judge0ClientService.submitCode(
                    resolved.get().language().id(),
                    sourceCode,
                    "",
                    resolved.get().engineTarget()
            );

            ExecutionResultResponse finalResult = null;
            for (int attempt = 0; attempt < 6; attempt++) {
                Thread.sleep(350);
                ExecutionResultResponse current = judge0ClientService.fetchExecutionResult(
                        submission.token(), submission.target(), false);
                if (current.terminal()) {
                    finalResult = current;
                    break;
                }
            }

            if (finalResult == null) {
                return new SyntaxCheckOutcome(null,
                        "Compiler pre-check did not finish within the fast window (program may require runtime input); proceeding with static analysis.");
            }

            String status = finalResult.status() != null ? finalResult.status() : "";
            if ("Compilation Error".equalsIgnoreCase(status)) {
                String excerpt = extractConciseCompilerError(finalResult.compileOutput());
                return new SyntaxCheckOutcome(
                        "Syntax / compilation errors detected in your code. Please fix them before using Intent Mode"
                                + (StringUtils.hasText(excerpt) ? ": " + excerpt : "."),
                        null
                );
            }

            if ("python".equals(normalizedLanguage) && "Runtime Error".equalsIgnoreCase(status)
                    && isPythonSyntaxStderr(finalResult.stderr())) {
                String excerpt = extractConciseCompilerError(finalResult.stderr());
                return new SyntaxCheckOutcome(
                        "Python syntax error detected in your code. Please fix it before using Intent Mode"
                                + (StringUtils.hasText(excerpt) ? ": " + excerpt : "."),
                        null
                );
            }

            if ("Runtime Error".equalsIgnoreCase(status) || "Time Limit Exceeded".equalsIgnoreCase(status)) {
                return new SyntaxCheckOutcome(null,
                        "Compiler pre-check with empty STDIN encountered '" + status
                                + "' (likely requires runtime input or runtime data); code was treated as syntactically valid for optimization.");
            }

            return new SyntaxCheckOutcome(null, null);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new SyntaxCheckOutcome(null, null);
        } catch (Exception ex) {
            log.debug("Skipping optional Judge0 syntax pre-check: {}", ex.getMessage());
            return new SyntaxCheckOutcome(null, null);
        }
    }

    private boolean isPythonSyntaxStderr(String stderr) {
        if (!StringUtils.hasText(stderr)) {
            return false;
        }
        return stderr.contains("SyntaxError:")
                || stderr.contains("IndentationError:")
                || stderr.contains("TabError:");
    }

    private String extractConciseCompilerError(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String singleLine = raw.replace("\r\n", "\n").trim();
        if (singleLine.length() > 260) {
            return singleLine.substring(0, 260) + "...";
        }
        return singleLine;
    }

    IntentModeResponse parseAndValidateResponse(
            String rawJson,
            String normalizedLanguage,
            String compilerLimitationNote) {

        if (!StringUtils.hasText(rawJson)) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI provider returned an empty response. Please click Retry.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson.trim());
        } catch (JsonProcessingException ex) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI provider returned malformed JSON output. Please click Retry.", ex);
        }

        if (root == null || !root.isObject()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI provider response did not match expected JSON object structure.");
        }

        if (!root.has("isAlreadyOptimal") || !root.get("isAlreadyOptimal").isBoolean()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response is missing required boolean field 'isAlreadyOptimal'.");
        }
        boolean isAlreadyOptimal = root.get("isAlreadyOptimal").asBoolean();

        String optimizedCode = root.hasNonNull("optimizedCode") && root.get("optimizedCode").isTextual()
                ? root.get("optimizedCode").asText()
                : "";
        if (!StringUtils.hasText(optimizedCode)) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response returned empty optimized source code.");
        }
        if (optimizedCode.contains("```")) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response included Markdown code fences inside source code. Please click Retry.");
        }

        ComplexityDetails originalComplexity = parseComplexity(root.get("originalComplexity"), "originalComplexity");
        ComplexityDetails optimizedComplexity = parseComplexity(root.get("optimizedComplexity"), "optimizedComplexity");

        List<String> optimizationDetails = parseStringList(root.get("optimizationDetails"));
        if (optimizationDetails.isEmpty()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response is missing optimization explanation details.");
        }

        List<String> limitations = new ArrayList<>(parseStringList(root.get("tradeOffsAndLimitations")));
        if (StringUtils.hasText(compilerLimitationNote)) {
            limitations.add(compilerLimitationNote);
        }

        String assumptions = root.hasNonNull("complexityAssumptions") && root.get("complexityAssumptions").isTextual()
                ? root.get("complexityAssumptions").asText().trim()
                : "";

        return new IntentModeResponse(
                "success",
                normalizedLanguage,
                isAlreadyOptimal,
                optimizedCode,
                originalComplexity,
                optimizedComplexity,
                List.copyOf(optimizationDetails),
                limitations.isEmpty() ? List.of() : List.copyOf(limitations),
                StringUtils.hasText(assumptions) ? assumptions : null
        );
    }

    private ComplexityDetails parseComplexity(JsonNode node, String fieldName) {
        if (node == null || !node.isObject()) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response is missing required object '" + fieldName + "'.");
        }
        String time = node.hasNonNull("time") && node.get("time").isTextual() ? node.get("time").asText().trim() : "";
        String space = node.hasNonNull("space") && node.get("space").isTextual() ? node.get("space").asText().trim() : "";
        if (!StringUtils.hasText(time) || !StringUtils.hasText(space)) {
            throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE",
                    "AI response '" + fieldName + "' must contain non-empty 'time' and 'space' Big-O values.");
        }
        return new ComplexityDetails(time, space);
    }

    private List<String> parseStringList(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return List.of();
        }
        List<String> items = new ArrayList<>();
        for (JsonNode entry : arrayNode) {
            if (entry != null && entry.isTextual() && StringUtils.hasText(entry.asText())) {
                items.add(entry.asText().trim());
            }
        }
        return items;
    }
}
