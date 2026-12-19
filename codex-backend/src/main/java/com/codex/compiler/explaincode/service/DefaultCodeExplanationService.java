package com.codex.compiler.explaincode.service;

import com.codex.compiler.explaincode.cache.CodeHashGenerator;
import com.codex.compiler.explaincode.cache.ExplanationCacheService;
import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.dto.DifficultyLevel;
import com.codex.compiler.explaincode.dto.ExplainCodeRequest;
import com.codex.compiler.explaincode.dto.ExplainCodeResponse;
import com.codex.compiler.explaincode.dto.ResponseLanguage;
import com.codex.compiler.explaincode.entity.ExplanationUsageLog;
import com.codex.compiler.explaincode.exception.CodeTooLargeException;
import com.codex.compiler.explaincode.exception.UnsupportedLanguageException;
import com.codex.compiler.explaincode.parser.ExplanationResponseParser;
import com.codex.compiler.explaincode.parser.OutputSanitizer;
import com.codex.compiler.explaincode.prompt.PromptTemplateBuilder;
import com.codex.compiler.explaincode.provider.LlmProviderClient;
import com.codex.compiler.explaincode.repository.ExplanationUsageLogRepository;
import com.codex.compiler.explaincode.resilience.ExplainRateLimiter;
import com.codex.compiler.explaincode.resilience.LlmResilienceExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates validation, secret scanning, two-level caching, rate limiting,
 * single-flight coalescing, resilient LLM calls, parsing, and usage logging.
 */
@Service
public class DefaultCodeExplanationService implements CodeExplanationService {

    private static final Map<String, String> LANGUAGE_DISPLAY_NAMES = Map.ofEntries(
            Map.entry("C", "C"),
            Map.entry("CPP", "C++"),
            Map.entry("JAVA", "Java"),
            Map.entry("PYTHON", "Python"),
            Map.entry("JAVASCRIPT", "JavaScript"),
            Map.entry("CSHARP", "C#"),
            Map.entry("PHP", "PHP"),
            Map.entry("GO", "Go"),
            Map.entry("RUBY", "Ruby"),
            Map.entry("TYPESCRIPT", "TypeScript"),
            Map.entry("RUST", "Rust"),
            Map.entry("KOTLIN", "Kotlin"),
            Map.entry("SWIFT", "Swift"),
            Map.entry("BASH", "Bash"),
            Map.entry("SQL", "SQL"),
            Map.entry("DART", "Dart"),
            Map.entry("SCALA", "Scala"),
            Map.entry("R", "R"),
            Map.entry("PERL", "Perl"),
            Map.entry("LUA", "Lua")
    );

    private final ExplainCodeProperties properties;
    private final CodeHashGenerator hashGenerator;
    private final ExplanationCacheService cacheService;
    private final ExplainRateLimiter rateLimiter;
    private final PromptTemplateBuilder promptBuilder;
    private final LlmProviderClient llmClient;
    private final LlmResilienceExecutor resilienceExecutor;
    private final ExplanationResponseParser responseParser;
    private final OutputSanitizer sanitizer;
    private final ExplanationUsageLogRepository usageLogRepository;

    public DefaultCodeExplanationService(
            ExplainCodeProperties properties,
            CodeHashGenerator hashGenerator,
            ExplanationCacheService cacheService,
            ExplainRateLimiter rateLimiter,
            PromptTemplateBuilder promptBuilder,
            LlmProviderClient llmClient,
            LlmResilienceExecutor resilienceExecutor,
            ExplanationResponseParser responseParser,
            OutputSanitizer sanitizer,
            ExplanationUsageLogRepository usageLogRepository) {
        this.properties = properties;
        this.hashGenerator = hashGenerator;
        this.cacheService = cacheService;
        this.rateLimiter = rateLimiter;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
        this.resilienceExecutor = resilienceExecutor;
        this.responseParser = responseParser;
        this.sanitizer = sanitizer;
        this.usageLogRepository = usageLogRepository;
    }

    @Override
    public ExplainCodeResponse explainCode(ExplainCodeRequest request, String clientIp) {
        String code = validateCode(request.getCode());
        String normalizedLanguage = normalizeLanguage(request.getLanguage());
        DifficultyLevel difficulty = parseDifficulty(request.getDifficultyLevel());
        ResponseLanguage responseLang = parseResponseLanguage(request.getResponseLanguage());
        boolean secretWarning = sanitizer.containsPotentialSecret(code);
        String ipHash = hashGenerator.sha256Hex(clientIp == null ? "local" : clientIp);
        String cacheKey = hashGenerator.generateCacheKey(code, normalizedLanguage, difficulty, responseLang);

        if (!request.isForceRefresh()) {
            Optional<ExplainCodeResponse> cached = cacheService.get(cacheKey);
            if (cached.isPresent()) {
                ExplainCodeResponse hit = cached.get();
                usageLogRepository.append(new ExplanationUsageLog(
                        UUID.randomUUID().toString(), ipHash, hit.explanationId(), true, "CACHE_HIT", Instant.now()));
                return hit;
            }
        }

        rateLimiter.checkAndAcquire(ipHash);

        String displayName = LANGUAGE_DISPLAY_NAMES.get(normalizedLanguage);
        PromptTemplateBuilder.BuiltExplainPrompt prompt = promptBuilder.build(displayName, code, difficulty, responseLang);

        if (request.isForceRefresh()) {
            ExplainCodeResponse fresh = invokeAndParse(prompt, normalizedLanguage, difficulty, responseLang, secretWarning);
            cacheService.put(cacheKey, fresh);
            usageLogRepository.append(new ExplanationUsageLog(
                    UUID.randomUUID().toString(), ipHash, fresh.explanationId(), false, "SUCCESS_REFRESH", Instant.now()));
            return fresh;
        }

        ExplainCodeResponse result = cacheService.computeSingleFlight(
                cacheKey,
                () -> invokeAndParse(prompt, normalizedLanguage, difficulty, responseLang, secretWarning)
        );
        usageLogRepository.append(new ExplanationUsageLog(
                UUID.randomUUID().toString(),
                ipHash,
                result.explanationId(),
                result.cacheHit(),
                result.cacheHit() ? "SINGLE_FLIGHT_HIT" : "SUCCESS",
                Instant.now()));
        return result;
    }

    private ExplainCodeResponse invokeAndParse(
            PromptTemplateBuilder.BuiltExplainPrompt prompt,
            String normalizedLanguage,
            DifficultyLevel difficulty,
            ResponseLanguage responseLang,
            boolean secretWarning) {
        long startNanos = System.nanoTime();
        LlmProviderClient.LlmRawResult raw = resilienceExecutor.execute(() -> llmClient.generateExplanation(prompt));
        long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        return responseParser.parseAndSanitize(
                raw.jsonContent(),
                normalizedLanguage,
                difficulty,
                responseLang,
                secretWarning,
                raw.modelName(),
                raw.tokensUsed(),
                latencyMs
        );
    }

    private String validateCode(String rawCode) {
        if (!StringUtils.hasText(rawCode)) {
            throw new IllegalArgumentException("Code cannot be blank.");
        }
        if (rawCode.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("Code contains disallowed null byte characters.");
        }
        if (rawCode.length() > properties.getMaxCodeChars()) {
            throw new CodeTooLargeException(
                    "Code length (" + rawCode.length() + " chars) exceeds maximum allowed limit of "
                            + properties.getMaxCodeChars() + " characters.");
        }
        return rawCode;
    }

    public String normalizeLanguage(String rawLanguage) {
        if (!StringUtils.hasText(rawLanguage)) {
            throw new UnsupportedLanguageException("Language must be specified.");
        }
        String key = rawLanguage.trim().toUpperCase(Locale.ROOT);
        String mapped = switch (key) {
            case "C++" -> "CPP";
            case "PY" -> "PYTHON";
            case "JS" -> "JAVASCRIPT";
            case "TS" -> "TYPESCRIPT";
            case "C#", "CS" -> "CSHARP";
            case "SH", "SHELL" -> "BASH";
            default -> key;
        };
        if (!LANGUAGE_DISPLAY_NAMES.containsKey(mapped)) {
            throw new UnsupportedLanguageException("Unsupported programming language for Explain Code: " + rawLanguage.trim());
        }
        return mapped;
    }

    private DifficultyLevel parseDifficulty(String raw) {
        if (!StringUtils.hasText(raw)) {
            return DifficultyLevel.SIMPLE;
        }
        try {
            return DifficultyLevel.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid difficultyLevel '" + raw.trim() + "'. Allowed: SIMPLE, BEGINNER_DEEP, INTERVIEW_PREP.");
        }
    }

    private ResponseLanguage parseResponseLanguage(String raw) {
        if (!StringUtils.hasText(raw)) {
            return ResponseLanguage.ENGLISH;
        }
        try {
            return ResponseLanguage.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid responseLanguage '" + raw.trim() + "'. Allowed: ENGLISH, HINDI, HINGLISH.");
        }
    }
}
