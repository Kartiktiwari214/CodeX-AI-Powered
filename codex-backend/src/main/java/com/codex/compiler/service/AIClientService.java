package com.codex.compiler.service;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.config.RestClientConfig;
import com.codex.compiler.exception.IntentModeException;
import com.codex.compiler.service.ai.AiProviderAdapter;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * External AI provider gateway with environment-variable key resolution, timeouts,
 * bounded transient retries, and uniform provider error mapping.
 * Never logs API keys or user source code.
 */
@Service
public class AIClientService {

    private static final Logger log = LoggerFactory.getLogger(AIClientService.class);

    private final RestClient aiRestClient;
    private final CompilerProperties properties;
    private final Environment environment;
    private final Map<String, AiProviderAdapter> adaptersByProvider;

    public AIClientService(
            RestClientConfig.AiRestClientTarget aiRestClientTarget,
            CompilerProperties properties,
            Environment environment,
            List<AiProviderAdapter> adapters) {
        this.aiRestClient = aiRestClientTarget.restClient();
        this.properties = properties;
        this.environment = environment;
        this.adaptersByProvider = adapters.stream()
                .collect(Collectors.toMap(
                        adapter -> adapter.providerKey().toLowerCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    @PostConstruct
    void logStartupConfiguration() {
        CompilerProperties.Ai aiConfig = properties.getAi();
        String providerKey = aiConfig.getProvider() == null
                ? "gemini"
                : aiConfig.getProvider().trim().toLowerCase(Locale.ROOT);
        AiProviderAdapter adapter = adaptersByProvider.get(providerKey);
        String effectiveModel = StringUtils.hasText(aiConfig.getModel())
                ? aiConfig.getModel().trim()
                : (adapter != null ? adapter.defaultModel() : "unknown");
        boolean keyConfigured = StringUtils.hasText(resolveApiKey(providerKey, aiConfig));
        log.info("AI Intent Mode initialized: provider={}, model={}, apiKeyConfigured={}",
                providerKey, effectiveModel, keyConfigured);
    }

    public String requestOptimizationJson(PromptBuilderService.BuiltPrompt prompt) {
        CompilerProperties.Ai aiConfig = properties.getAi();
        String providerKey = aiConfig.getProvider() == null
                ? "gemini"
                : aiConfig.getProvider().trim().toLowerCase(Locale.ROOT);

        AiProviderAdapter adapter = adaptersByProvider.get(providerKey);
        if (adapter == null) {
            throw new IntentModeException(HttpStatus.INTERNAL_SERVER_ERROR, "AI_PROVIDER_UNSUPPORTED",
                    "Configured AI provider '" + providerKey + "' is not supported. Use 'gemini' or 'openai'.");
        }

        String apiKey = resolveApiKey(providerKey, aiConfig);
        if (!StringUtils.hasText(apiKey)) {
            throw new IntentModeException(HttpStatus.SERVICE_UNAVAILABLE, "AI_NOT_CONFIGURED",
                    "AI Intent Mode is not configured cleanly: set "
                            + ("openai".equals(providerKey) ? "OPENAI_API_KEY" : "GEMINI_API_KEY")
                            + " (or CODEX_AI_API_KEY) on the backend server.");
        }

        int maxAttempts = Math.max(1, 1 + aiConfig.getMaxRetries());
        RuntimeException lastTransient = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                log.debug("Dispatching Intent Mode request to provider={} model={} attempt={}/{}",
                        providerKey,
                        StringUtils.hasText(aiConfig.getModel()) ? aiConfig.getModel().trim() : adapter.defaultModel(),
                        attempt,
                        maxAttempts);
                return adapter.generateStructuredJson(aiRestClient, aiConfig, apiKey, prompt);
            } catch (ResourceAccessException ex) {
                lastTransient = translateResourceAccessException(ex, providerKey);
                if (attempt < maxAttempts) {
                    log.warn("Transient AI transport failure on provider={} (attempt {}/{}): {}",
                            providerKey, attempt, maxAttempts, ex.getMessage());
                    sleepBackoff(attempt);
                }
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                if (isRetryableHttpStatus(code) && attempt < maxAttempts) {
                    lastTransient = translateHttpStatusException(ex, providerKey);
                    log.warn("Transient AI HTTP {} from provider={} (attempt {}/{}); retrying",
                            code, providerKey, attempt, maxAttempts);
                    sleepBackoff(attempt);
                    continue;
                }
                throw translateHttpStatusException(ex, providerKey);
            } catch (IntentModeException ex) {
                throw ex;
            } catch (RestClientException ex) {
                throw new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_CLIENT_ERROR",
                        "Unexpected communication failure with AI provider (" + providerKey + ").", ex);
            }
        }

        throw lastTransient != null
                ? lastTransient
                : new IntentModeException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                        "AI optimization service failed after " + maxAttempts + " attempts.");
    }

    private String resolveApiKey(String providerKey, CompilerProperties.Ai aiConfig) {
        String primaryEnvName = "openai".equals(providerKey) ? "OPENAI_API_KEY" : "GEMINI_API_KEY";

        String primaryEnv = environment.getProperty(primaryEnvName);
        if (StringUtils.hasText(primaryEnv)) {
            return primaryEnv.trim();
        }
        if (StringUtils.hasText(aiConfig.getApiKey())) {
            return aiConfig.getApiKey().trim();
        }
        String fallbackCodexEnv = environment.getProperty("CODEX_AI_API_KEY");
        if (StringUtils.hasText(fallbackCodexEnv)) {
            return fallbackCodexEnv.trim();
        }
        String genericEnv = environment.getProperty("AI_API_KEY");
        if (StringUtils.hasText(genericEnv)) {
            return genericEnv.trim();
        }
        if (aiConfig.isWindowsRegistryFallback() && isWindowsOs()) {
            String regPrimary = readWindowsRegistryEnv(primaryEnvName);
            if (StringUtils.hasText(regPrimary)) {
                return regPrimary.trim();
            }
            String regCodex = readWindowsRegistryEnv("CODEX_AI_API_KEY");
            if (StringUtils.hasText(regCodex)) {
                return regCodex.trim();
            }
        }
        return "";
    }

    private boolean isWindowsOs() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * Reads Windows User/Machine persistent environment variables so {@code setx} updates work
     * even when the backend is launched from an already-open IDE or terminal process.
     */
    private String readWindowsRegistryEnv(String varName) {
        for (String hive : List.of(
                "HKCU\\Environment",
                "HKLM\\SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment")) {
            try {
                Process p = new ProcessBuilder("reg.exe", "query", hive, "/v", varName)
                        .redirectErrorStream(true)
                        .start();
                boolean finished = p.waitFor(2, TimeUnit.SECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    continue;
                }
                if (p.exitValue() != 0) {
                    continue;
                }
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith(varName)) {
                            int regIdx = trimmed.indexOf("REG_");
                            if (regIdx > 0) {
                                int afterType = trimmed.indexOf(' ', regIdx);
                                if (afterType > 0) {
                                    String val = trimmed.substring(afterType).trim();
                                    if (StringUtils.hasText(val)) {
                                        return val;
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Registry lookup is strictly best-effort
            }
        }
        return "";
    }

    private boolean isRetryableHttpStatus(int statusCode) {
        return statusCode == 429 || (statusCode >= 500 && statusCode <= 599);
    }

    private IntentModeException translateResourceAccessException(ResourceAccessException ex, String providerKey) {
        Throwable cause = ex.getCause();
        if (cause instanceof SocketTimeoutException || containsTimeoutMessage(ex.getMessage())) {
            return new IntentModeException(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT",
                    "AI provider (" + providerKey + ") timed out while analyzing your code. Please click Retry.", ex);
        }
        return new IntentModeException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNREACHABLE",
                "Unable to reach AI provider (" + providerKey + "). Check network connectivity and try again.", ex);
    }

    private IntentModeException translateHttpStatusException(HttpStatusCodeException ex, String providerKey) {
        int rawCode = ex.getStatusCode().value();
        if (rawCode == 401 || rawCode == 403) {
            return new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_AUTH_ERROR",
                    "AI provider (" + providerKey + ") rejected the configured API credentials.", ex);
        }
        if (rawCode == 429) {
            return new IntentModeException(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMITED",
                    "AI provider rate limit reached. Please wait a moment and click Retry.", ex);
        }
        if (rawCode == 400) {
            String respBody = ex.getResponseBodyAsString();
            if (respBody.contains("API_KEY_INVALID") || respBody.contains("API key not valid")) {
                return new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_AUTH_ERROR",
                        "AI provider (" + providerKey + ") rejected the configured API key. Please verify GEMINI_API_KEY.", ex);
            }
            return new IntentModeException(HttpStatus.BAD_REQUEST, "AI_BAD_REQUEST",
                    "AI provider rejected the optimization request payload.", ex);
        }
        if (rawCode == 404) {
            return new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_MODEL_NOT_FOUND",
                    "Configured AI model (" + providerKey + ") was not found or is unavailable for this API key.", ex);
        }
        if (rawCode >= 500) {
            return new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_PROVIDER_ERROR",
                    "AI provider (" + providerKey + ") returned temporary upstream error HTTP " + rawCode + ".", ex);
        }
        return new IntentModeException(HttpStatus.BAD_GATEWAY, "AI_HTTP_ERROR",
                "AI provider (" + providerKey + ") returned HTTP " + rawCode + ".", ex);
    }

    private boolean containsTimeoutMessage(String msg) {
        return msg != null && msg.toLowerCase(Locale.ROOT).contains("timed out");
    }

    private void sleepBackoff(int attempt) {
        try {
            Thread.sleep(350L * attempt);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
