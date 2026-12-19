package com.codex.compiler.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

/**
 * Strongly typed configuration properties for Judge0 integration, execution limits,
 * polling settings, and CORS policy.
 */
@Validated
@ConfigurationProperties(prefix = "compiler")
public class CompilerProperties {

    @Valid
    private final Judge0 judge0 = new Judge0();

    @Valid
    private final Limits limits = new Limits();

    @Valid
    private final Polling polling = new Polling();

    @Valid
    private final Cors cors = new Cors();

    @Valid
    private final Ai ai = new Ai();

    public Judge0 getJudge0() {
        return judge0;
    }

    public Limits getLimits() {
        return limits;
    }

    public Polling getPolling() {
        return polling;
    }

    public Cors getCors() {
        return cors;
    }

    public Ai getAi() {
        return ai;
    }

    public static class Judge0 {

        @NotBlank(message = "compiler.judge0.base-url must not be blank")
        private String baseUrl = "http://localhost:2358";

        private String fallbackBaseUrl = "https://ce.judge0.com";
        private boolean fallbackEnabled = true;

        private String apiKey = "";
        private String apiKeyHeader = "X-Auth-Token";
        private String rapidapiHost = "";

        @Positive
        private int connectTimeoutMs = 2500;

        @Positive
        private int readTimeoutMs = 12000;

        @Min(10)
        private long languageCacheTtlSeconds = 300;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getFallbackBaseUrl() {
            return fallbackBaseUrl;
        }

        public void setFallbackBaseUrl(String fallbackBaseUrl) {
            this.fallbackBaseUrl = fallbackBaseUrl;
        }

        public boolean isFallbackEnabled() {
            return fallbackEnabled;
        }

        public void setFallbackEnabled(boolean fallbackEnabled) {
            this.fallbackEnabled = fallbackEnabled;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getApiKeyHeader() {
            return apiKeyHeader;
        }

        public void setApiKeyHeader(String apiKeyHeader) {
            this.apiKeyHeader = apiKeyHeader;
        }

        public String getRapidapiHost() {
            return rapidapiHost;
        }

        public void setRapidapiHost(String rapidapiHost) {
            this.rapidapiHost = rapidapiHost;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public long getLanguageCacheTtlSeconds() {
            return languageCacheTtlSeconds;
        }

        public void setLanguageCacheTtlSeconds(long languageCacheTtlSeconds) {
            this.languageCacheTtlSeconds = languageCacheTtlSeconds;
        }
    }

    public static class Limits {

        @Min(256)
        @Max(1048576)
        private int maxSourceBytes = 65536;

        @Min(256)
        @Max(262144)
        private int maxStdinBytes = 16384;

        @Min(1024)
        @Max(2097152)
        private int maxOutputBytes = 131072;

        @Min(1)
        @Max(200)
        private int maxConcurrentSubmissions = 20;

        @Positive
        private double cpuTimeLimitSeconds = 5.0;

        @Positive
        private double wallTimeLimitSeconds = 10.0;

        @Min(16000)
        private int memoryLimitKb = 256000;

        @Min(64)
        private int maxFileSizeKb = 1024;

        private boolean enableNetwork = false;

        public int getMaxSourceBytes() {
            return maxSourceBytes;
        }

        public void setMaxSourceBytes(int maxSourceBytes) {
            this.maxSourceBytes = maxSourceBytes;
        }

        public int getMaxStdinBytes() {
            return maxStdinBytes;
        }

        public void setMaxStdinBytes(int maxStdinBytes) {
            this.maxStdinBytes = maxStdinBytes;
        }

        public int getMaxOutputBytes() {
            return maxOutputBytes;
        }

        public void setMaxOutputBytes(int maxOutputBytes) {
            this.maxOutputBytes = maxOutputBytes;
        }

        public int getMaxConcurrentSubmissions() {
            return maxConcurrentSubmissions;
        }

        public void setMaxConcurrentSubmissions(int maxConcurrentSubmissions) {
            this.maxConcurrentSubmissions = maxConcurrentSubmissions;
        }

        public double getCpuTimeLimitSeconds() {
            return cpuTimeLimitSeconds;
        }

        public void setCpuTimeLimitSeconds(double cpuTimeLimitSeconds) {
            this.cpuTimeLimitSeconds = cpuTimeLimitSeconds;
        }

        public double getWallTimeLimitSeconds() {
            return wallTimeLimitSeconds;
        }

        public void setWallTimeLimitSeconds(double wallTimeLimitSeconds) {
            this.wallTimeLimitSeconds = wallTimeLimitSeconds;
        }

        public int getMemoryLimitKb() {
            return memoryLimitKb;
        }

        public void setMemoryLimitKb(int memoryLimitKb) {
            this.memoryLimitKb = memoryLimitKb;
        }

        public int getMaxFileSizeKb() {
            return maxFileSizeKb;
        }

        public void setMaxFileSizeKb(int maxFileSizeKb) {
            this.maxFileSizeKb = maxFileSizeKb;
        }

        public boolean isEnableNetwork() {
            return enableNetwork;
        }

        public void setEnableNetwork(boolean enableNetwork) {
            this.enableNetwork = enableNetwork;
        }
    }

    public static class Polling {

        @Min(250)
        private long intervalMs = 750;

        @Min(2000)
        private long maxDurationMs = 25000;

        @Min(30)
        private long submissionTtlSeconds = 600;

        public long getIntervalMs() {
            return intervalMs;
        }

        public void setIntervalMs(long intervalMs) {
            this.intervalMs = intervalMs;
        }

        public long getMaxDurationMs() {
            return maxDurationMs;
        }

        public void setMaxDurationMs(long maxDurationMs) {
            this.maxDurationMs = maxDurationMs;
        }

        public long getSubmissionTtlSeconds() {
            return submissionTtlSeconds;
        }

        public void setSubmissionTtlSeconds(long submissionTtlSeconds) {
            this.submissionTtlSeconds = submissionTtlSeconds;
        }
    }

    public static class Cors {

        private List<String> allowedOrigins = new ArrayList<>(
                List.of("http://localhost:8080", "http://127.0.0.1:8080")
        );

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }
    }

    public static class Ai {

        @NotBlank(message = "compiler.ai.provider must not be blank")
        private String provider = "gemini";

        private String apiKey = "";
        private String model = "";
        private String baseUrl = "";

        @Positive
        private int connectTimeoutMs = 5000;

        @Positive
        private int readTimeoutMs = 25000;

        @Min(0)
        @Max(4)
        private int maxRetries = 2;

        @Min(256)
        @Max(262144)
        private int maxSourceBytes = 32768;

        @Min(256)
        @Max(16384)
        private int maxOutputTokens = 4096;

        private boolean validateSyntaxBeforeOptimize = true;
        private boolean windowsRegistryFallback = true;

        @Min(5)
        @Max(3600)
        private int rateLimitWindowSeconds = 60;

        @Min(1)
        @Max(120)
        private int rateLimitMaxRequests = 12;

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public int getMaxSourceBytes() {
            return maxSourceBytes;
        }

        public void setMaxSourceBytes(int maxSourceBytes) {
            this.maxSourceBytes = maxSourceBytes;
        }

        public int getMaxOutputTokens() {
            return maxOutputTokens;
        }

        public void setMaxOutputTokens(int maxOutputTokens) {
            this.maxOutputTokens = maxOutputTokens;
        }

        public boolean isValidateSyntaxBeforeOptimize() {
            return validateSyntaxBeforeOptimize;
        }

        public void setValidateSyntaxBeforeOptimize(boolean validateSyntaxBeforeOptimize) {
            this.validateSyntaxBeforeOptimize = validateSyntaxBeforeOptimize;
        }

        public boolean isWindowsRegistryFallback() {
            return windowsRegistryFallback;
        }

        public void setWindowsRegistryFallback(boolean windowsRegistryFallback) {
            this.windowsRegistryFallback = windowsRegistryFallback;
        }

        public int getRateLimitWindowSeconds() {
            return rateLimitWindowSeconds;
        }

        public void setRateLimitWindowSeconds(int rateLimitWindowSeconds) {
            this.rateLimitWindowSeconds = rateLimitWindowSeconds;
        }

        public int getRateLimitMaxRequests() {
            return rateLimitMaxRequests;
        }

        public void setRateLimitMaxRequests(int rateLimitMaxRequests) {
            this.rateLimitMaxRequests = rateLimitMaxRequests;
        }
    }
}
