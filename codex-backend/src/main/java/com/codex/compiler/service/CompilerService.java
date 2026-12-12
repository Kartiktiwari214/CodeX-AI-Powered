package com.codex.compiler.service;

import com.codex.compiler.client.Judge0Client;
import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.dto.CodeExecutionRequest;
import com.codex.compiler.dto.ExecutionResultResponse;
import com.codex.compiler.dto.LanguageResponse;
import com.codex.compiler.dto.SubmissionResponse;
import com.codex.compiler.exception.Judge0ApiException;
import com.codex.compiler.util.ExecutionStatusMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Orchestrates request validation, concurrency throttling, submission metadata tracking,
 * and asynchronous result retrieval via Judge0.
 */
@Service
public class CompilerService {

    private static final Pattern SAFE_TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{8,128}$");

    public static final class SubmissionMetadata {
        private final String token;
        private final Integer languageId;
        private final String languageName;
        private final Judge0Client.EngineTarget engineTarget;
        private final Instant submittedAt;
        private volatile boolean terminal;

        public SubmissionMetadata(
                String token,
                Integer languageId,
                String languageName,
                Judge0Client.EngineTarget engineTarget,
                Instant submittedAt) {
            this.token = token;
            this.languageId = languageId;
            this.languageName = languageName;
            this.engineTarget = engineTarget;
            this.submittedAt = submittedAt;
            this.terminal = false;
        }

        public String getToken() {
            return token;
        }

        public Integer getLanguageId() {
            return languageId;
        }

        public String getLanguageName() {
            return languageName;
        }

        public Judge0Client.EngineTarget getEngineTarget() {
            return engineTarget;
        }

        public Instant getSubmittedAt() {
            return submittedAt;
        }

        public boolean isTerminal() {
            return terminal;
        }

        public void markTerminal() {
            this.terminal = true;
        }
    }

    private final LanguageService languageService;
    private final Judge0ClientService judge0ClientService;
    private final CompilerProperties properties;
    private final ConcurrentHashMap<String, SubmissionMetadata> submissionTracker = new ConcurrentHashMap<>();

    public CompilerService(
            LanguageService languageService,
            Judge0ClientService judge0ClientService,
            CompilerProperties properties) {
        this.languageService = languageService;
        this.judge0ClientService = judge0ClientService;
        this.properties = properties;
    }

    public SubmissionResponse submitExecution(CodeExecutionRequest request) {
        validatePayloadConstraints(request);

        LanguageService.ResolvedLanguage resolved = languageService.resolveLanguageForExecution(request.getLanguageId())
                .orElseThrow(() -> new Judge0ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_LANGUAGE_ID",
                        "Unsupported or invalid languageId: " + request.getLanguageId()
                ));
        LanguageResponse language = resolved.language();

        Instant now = Instant.now();
        evictExpiredSubmissions(now);

        long activeCount = countActiveSubmissions();
        int maxConcurrent = properties.getLimits().getMaxConcurrentSubmissions();
        if (activeCount >= maxConcurrent) {
            throw new Judge0ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "TOO_MANY_CONCURRENT_SUBMISSIONS",
                    "Maximum concurrent execution limit (" + maxConcurrent + ") reached. Please wait a moment."
            );
        }

        Judge0Client.SubmissionCreateResult dispatch = judge0ClientService.submitCode(
                language.id(),
                request.getSourceCode(),
                request.getStdin(),
                resolved.engineTarget()
        );

        submissionTracker.put(
                dispatch.token(),
                new SubmissionMetadata(dispatch.token(), language.id(), language.name(), dispatch.target(), now)
        );

        return new SubmissionResponse(
                dispatch.token(),
                1,
                ExecutionStatusMapper.STATUS_PROCESSING,
                "In Queue",
                language.id(),
                language.name(),
                now
        );
    }

    public ExecutionResultResponse getExecutionResult(String token) {
        if (token == null || !SAFE_TOKEN_PATTERN.matcher(token.trim()).matches()) {
            throw new Judge0ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SUBMISSION_TOKEN",
                    "Submission token format is invalid."
            );
        }

        String cleanToken = token.trim();
        SubmissionMetadata metadata = submissionTracker.get(cleanToken);
        Judge0Client.EngineTarget target = metadata != null
                ? metadata.getEngineTarget()
                : Judge0Client.EngineTarget.PRIMARY;
        boolean allowFallbackOnUnreachable = (metadata == null);

        ExecutionResultResponse result = judge0ClientService.fetchExecutionResult(
                cleanToken, target, allowFallbackOnUnreachable);

        if (metadata != null && result.terminal()) {
            metadata.markTerminal();
        }
        evictExpiredSubmissions(Instant.now());

        return result;
    }

    public int getActiveSubmissionCount() {
        evictExpiredSubmissions(Instant.now());
        return (int) countActiveSubmissions();
    }

    private void validatePayloadConstraints(CodeExecutionRequest request) {
        CompilerProperties.Limits limits = properties.getLimits();
        String sourceCode = request.getSourceCode();
        if (sourceCode == null || sourceCode.isBlank()) {
            throw new Judge0ApiException(HttpStatus.BAD_REQUEST, "EMPTY_SOURCE_CODE",
                    "Source code must not be empty.");
        }
        if (sourceCode.indexOf('\u0000') >= 0) {
            throw new Judge0ApiException(HttpStatus.BAD_REQUEST, "INVALID_SOURCE_CODE",
                    "Source code contains disallowed null byte characters.");
        }
        int sourceBytes = sourceCode.getBytes(StandardCharsets.UTF_8).length;
        if (sourceBytes > limits.getMaxSourceBytes()) {
            throw new Judge0ApiException(HttpStatus.BAD_REQUEST, "SOURCE_TOO_LARGE",
                    "Source code size (" + sourceBytes + " bytes) exceeds maximum limit of "
                            + limits.getMaxSourceBytes() + " bytes.");
        }

        String stdin = request.getStdin() != null ? request.getStdin() : "";
        if (stdin.indexOf('\u0000') >= 0) {
            throw new Judge0ApiException(HttpStatus.BAD_REQUEST, "INVALID_STDIN",
                    "Standard input contains disallowed null byte characters.");
        }
        int stdinBytes = stdin.getBytes(StandardCharsets.UTF_8).length;
        if (stdinBytes > limits.getMaxStdinBytes()) {
            throw new Judge0ApiException(HttpStatus.BAD_REQUEST, "STDIN_TOO_LARGE",
                    "Standard input size (" + stdinBytes + " bytes) exceeds maximum limit of "
                            + limits.getMaxStdinBytes() + " bytes.");
        }
    }

    private long countActiveSubmissions() {
        long count = 0;
        for (SubmissionMetadata metadata : submissionTracker.values()) {
            if (!metadata.isTerminal()) {
                count++;
            }
        }
        return count;
    }

    private void evictExpiredSubmissions(Instant now) {
        long ttlSeconds = properties.getPolling().getSubmissionTtlSeconds();
        Instant cutoff = now.minusSeconds(ttlSeconds);
        Instant terminalCutoff = now.minusSeconds(Math.min(60, ttlSeconds));

        Iterator<Map.Entry<String, SubmissionMetadata>> iterator = submissionTracker.entrySet().iterator();
        while (iterator.hasNext()) {
            SubmissionMetadata metadata = iterator.next().getValue();
            if (metadata.getSubmittedAt().isBefore(cutoff)
                    || (metadata.isTerminal() && metadata.getSubmittedAt().isBefore(terminalCutoff))) {
                iterator.remove();
            }
        }
    }
}
