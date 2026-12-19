package com.codex.compiler.explaincode.resilience;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.exception.LlmProviderException;
import com.codex.compiler.explaincode.exception.LlmTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Executes LLM calls with bounded transient retries and a lightweight circuit breaker.
 * Never retries invalid requests (400) or authentication errors (401/403/API_KEY_INVALID).
 */
@Component
public class LlmResilienceExecutor {

    private static final Logger log = LoggerFactory.getLogger(LlmResilienceExecutor.class);

    private final ExplainCodeProperties properties;
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicReference<Instant> circuitOpenUntil = new AtomicReference<>(Instant.EPOCH);

    public LlmResilienceExecutor(ExplainCodeProperties properties) {
        this.properties = properties;
    }

    public <T> T execute(Supplier<T> operation) {
        Instant now = Instant.now();
        Instant openUntil = circuitOpenUntil.get();
        if (now.isBefore(openUntil)) {
            throw new LlmProviderException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_CIRCUIT_OPEN",
                    "AI explanation service is temporarily paused after repeated failures. Please retry shortly.");
        }

        int maxAttempts = Math.max(1, 1 + properties.getMaxRetries());
        RuntimeException lastTransient = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                T result = operation.get();
                consecutiveFailures.set(0);
                circuitOpenUntil.set(Instant.EPOCH);
                return result;
            } catch (ResourceAccessException ex) {
                if (isTimeout(ex)) {
                    lastTransient = new LlmTimeoutException("Gemini request timed out. Please retry.", ex);
                } else {
                    lastTransient = new LlmProviderException(
                            HttpStatus.SERVICE_UNAVAILABLE,
                            "AI_UNREACHABLE",
                            "Unable to reach Gemini API. Check network connectivity.",
                            ex);
                }
                if (attempt < maxAttempts) {
                    log.warn("Transient LLM transport error (attempt {}/{}), retrying", attempt, maxAttempts);
                    sleepBackoff(attempt);
                }
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                if ((code == 429 || code >= 500) && attempt < maxAttempts) {
                    lastTransient = mapHttpException(ex);
                    log.warn("Transient LLM HTTP {} (attempt {}/{}), retrying", code, attempt, maxAttempts);
                    sleepBackoff(attempt);
                    continue;
                }
                if (code >= 500 || code == 429) {
                    recordFailure();
                }
                throw mapHttpException(ex);
            } catch (LlmProviderException ex) {
                if (ex.getStatus().is5xxServerError()) {
                    recordFailure();
                }
                throw ex;
            } catch (RestClientException ex) {
                if (hasCause(ex, IOException.class)) {
                    lastTransient = hasCause(ex, SocketTimeoutException.class)
                            ? new LlmTimeoutException("Gemini request timed out. Please retry.", ex)
                            : new LlmProviderException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNREACHABLE",
                                    "Network connection reset while reading Gemini API response. Please retry.", ex);
                    if (attempt < maxAttempts) {
                        log.warn("Transient LLM RestClient IO error (attempt {}/{}), retrying", attempt, maxAttempts);
                        sleepBackoff(attempt);
                        continue;
                    }
                    break;
                }
                throw new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_CLIENT_ERROR",
                        "Unexpected communication failure with Gemini API.", ex);
            }
        }

        recordFailure();
        throw lastTransient != null
                ? lastTransient
                : new LlmProviderException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI service unavailable.");
    }

    private boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        Throwable cur = ex;
        while (cur != null) {
            if (type.isInstance(cur)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private void recordFailure() {
        int count = consecutiveFailures.incrementAndGet();
        if (count >= Math.max(1, properties.getCircuitBreakerFailureThreshold())) {
            circuitOpenUntil.set(Instant.now().plusSeconds(Math.max(5, properties.getCircuitBreakerOpenSeconds())));
            consecutiveFailures.set(0);
            log.warn("Explain Code circuit breaker opened for {}s", properties.getCircuitBreakerOpenSeconds());
        }
    }

    private LlmProviderException mapHttpException(HttpStatusCodeException ex) {
        int code = ex.getStatusCode().value();
        String body = ex.getResponseBodyAsString();
        if (code == 400 && (body.contains("API_KEY_INVALID") || body.contains("API key not valid"))) {
            return new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_AUTH_ERROR",
                    "Gemini API rejected the configured API key. Please verify CODEX_AI_API_KEY / GEMINI_API_KEY.", ex);
        }
        if (code == 401 || code == 403) {
            return new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_AUTH_ERROR",
                    "Gemini API authentication failed. Please verify your API key.", ex);
        }
        if (code == 404) {
            return new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_MODEL_NOT_FOUND",
                    "Configured Gemini model was not found or is unavailable for this API key.", ex);
        }
        if (code == 429) {
            return new LlmProviderException(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMITED",
                    "Gemini API rate limit reached. Please wait a moment and try again.", ex);
        }
        if (code == 400) {
            return new LlmProviderException(HttpStatus.BAD_REQUEST, "AI_BAD_REQUEST",
                    "Gemini API rejected the explanation request payload.", ex);
        }
        return new LlmProviderException(HttpStatus.BAD_GATEWAY, "AI_PROVIDER_ERROR",
                "Gemini API returned HTTP " + code + ".", ex);
    }

    private boolean isTimeout(ResourceAccessException ex) {
        if (ex.getCause() instanceof SocketTimeoutException) {
            return true;
        }
        String msg = ex.getMessage();
        return msg != null && msg.toLowerCase(Locale.ROOT).contains("timed out");
    }

    private void sleepBackoff(int attempt) {
        try {
            Thread.sleep(300L * attempt);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
