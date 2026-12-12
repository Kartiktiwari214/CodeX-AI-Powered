package com.codex.compiler.service;

import com.codex.compiler.client.Judge0Client;
import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.dto.ExecutionResultResponse;
import com.codex.compiler.exception.Judge0ApiException;
import com.codex.compiler.util.ExecutionStatusMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates Judge0 operations, timing measurements, health checks, and safe output truncation.
 */
@Service
public class Judge0ClientService {

    private static final String TRUNCATION_NOTICE = "\n... [output truncated to protect browser and server memory]";

    public record Judge0HealthStatus(
            boolean up,
            long responseTimeMs,
            String engineMode,
            String message
    ) {
    }

    private final Judge0Client judge0Client;
    private final CompilerProperties properties;
    private final ExecutionStatusMapper statusMapper;

    public Judge0ClientService(
            Judge0Client judge0Client,
            CompilerProperties properties,
            ExecutionStatusMapper statusMapper) {
        this.judge0Client = judge0Client;
        this.properties = properties;
        this.statusMapper = statusMapper;
    }

    public Judge0Client.LanguagesFetchResult fetchRawLanguages() {
        return judge0Client.fetchLanguages();
    }

    public Judge0Client.SubmissionCreateResult submitCode(
            Integer languageId,
            String sourceCode,
            String stdin,
            Judge0Client.EngineTarget preferredTarget) {
        CompilerProperties.Limits limits = properties.getLimits();
        Judge0Client.Judge0SubmissionPayload payload = new Judge0Client.Judge0SubmissionPayload(
                languageId,
                sourceCode,
                stdin,
                limits.getCpuTimeLimitSeconds(),
                limits.getWallTimeLimitSeconds(),
                limits.getMemoryLimitKb(),
                limits.getMaxFileSizeKb(),
                limits.isEnableNetwork(),
                false
        );
        return judge0Client.createSubmission(payload, preferredTarget);
    }

    public ExecutionResultResponse fetchExecutionResult(String token, Judge0Client.EngineTarget target) {
        return fetchExecutionResult(token, target, false);
    }

    public ExecutionResultResponse fetchExecutionResult(
            String token,
            Judge0Client.EngineTarget target,
            boolean allowFallbackOnUnreachable) {
        long startNanos = System.nanoTime();
        Judge0Client.Judge0SubmissionResult raw = judge0Client.getSubmissionResult(token, target, allowFallbackOnUnreachable);
        long responseMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        Integer statusId = raw.status() != null ? raw.status().id() : null;
        String rawDescription = raw.status() != null ? raw.status().description() : null;
        ExecutionStatusMapper.MappedStatus mappedStatus = statusMapper.map(statusId, rawDescription);

        int maxBytes = properties.getLimits().getMaxOutputBytes();
        TruncatedText stdout = truncateUtf8(raw.stdout(), maxBytes);
        TruncatedText stderr = truncateUtf8(combineErrorStreams(raw.stderr(), raw.message()), maxBytes);
        TruncatedText compileOutput = truncateUtf8(raw.compileOutput(), maxBytes);

        boolean anyTruncated = stdout.truncated() || stderr.truncated() || compileOutput.truncated();

        return new ExecutionResultResponse(
                raw.token() != null ? raw.token() : token,
                stdout.text(),
                stderr.text(),
                compileOutput.text(),
                mappedStatus.label(),
                statusId,
                mappedStatus.defaultDescription(),
                raw.time(),
                raw.memory(),
                responseMs,
                mappedStatus.terminal(),
                anyTruncated
        );
    }

    public Judge0HealthStatus checkHealth() {
        long startNanos = System.nanoTime();
        try {
            Judge0Client.LanguagesFetchResult result = judge0Client.fetchLanguages();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            String mode = result.target() == Judge0Client.EngineTarget.FALLBACK ? "FALLBACK" : "LOCAL";
            String detail = result.target() == Judge0Client.EngineTarget.FALLBACK
                    ? "Local Judge0 unavailable; connected via Judge0 CE fallback (" + result.targetUrl()
                    + ", " + result.languages().size() + " runtimes)"
                    : "Connected to Judge0 at " + result.targetUrl()
                    + " (" + result.languages().size() + " runtimes advertised)";
            return new Judge0HealthStatus(true, elapsedMs, mode, detail);
        } catch (Judge0ApiException ex) {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            return new Judge0HealthStatus(false, elapsedMs, "OFFLINE", ex.getMessage());
        }
    }

    private String combineErrorStreams(String stderr, String message) {
        boolean hasStderr = stderr != null && !stderr.isEmpty();
        boolean hasMessage = message != null && !message.isEmpty();
        if (hasStderr && hasMessage) {
            return stderr + "\n" + message;
        }
        if (hasStderr) {
            return stderr;
        }
        return hasMessage ? message : null;
    }

    private record TruncatedText(String text, boolean truncated) {
    }

    private TruncatedText truncateUtf8(String value, int maxBytes) {
        if (value == null) {
            return new TruncatedText(null, false);
        }
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        if (utf8.length <= maxBytes) {
            return new TruncatedText(value, false);
        }
        int safeEnd = maxBytes;
        while (safeEnd > 0 && (utf8[safeEnd] & 0xC0) == 0x80) {
            safeEnd--;
        }
        String prefix = new String(utf8, 0, safeEnd, StandardCharsets.UTF_8);
        return new TruncatedText(prefix + TRUNCATION_NOTICE, true);
    }
}
