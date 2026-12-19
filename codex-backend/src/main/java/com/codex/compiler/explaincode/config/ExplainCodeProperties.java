package com.codex.compiler.explaincode.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Isolated configuration properties for the Explain Code module.
 */
@Component
@ConfigurationProperties(prefix = "codex.explaincode")
public class ExplainCodeProperties {

    private int maxCodeChars = 10000;
    private long cacheTtlSeconds = 7L * 24L * 3600L; // 7 days
    private int l1MaxEntries = 500;
    private boolean l2FileCacheEnabled = true;
    private String l2CacheDir = "./data/explain-code-cache";
    private int rateLimitWindowSeconds = 60;
    private int rateLimitMaxRequests = 10;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 25000;
    private int maxRetries = 2;
    private int circuitBreakerFailureThreshold = 4;
    private long circuitBreakerOpenSeconds = 30;
    private int maxOutputTokens = 8192;
    private String geminiBaseUrl = "https://generativelanguage.googleapis.com";
    private String geminiModel = "gemini-3.5-flash-lite";
    private boolean windowsRegistryFallback = true;

    public int getMaxCodeChars() { return maxCodeChars; }
    public void setMaxCodeChars(int maxCodeChars) { this.maxCodeChars = maxCodeChars; }

    public long getCacheTtlSeconds() { return cacheTtlSeconds; }
    public void setCacheTtlSeconds(long cacheTtlSeconds) { this.cacheTtlSeconds = cacheTtlSeconds; }

    public int getL1MaxEntries() { return l1MaxEntries; }
    public void setL1MaxEntries(int l1MaxEntries) { this.l1MaxEntries = l1MaxEntries; }

    public boolean isL2FileCacheEnabled() { return l2FileCacheEnabled; }
    public void setL2FileCacheEnabled(boolean l2FileCacheEnabled) { this.l2FileCacheEnabled = l2FileCacheEnabled; }

    public String getL2CacheDir() { return l2CacheDir; }
    public void setL2CacheDir(String l2CacheDir) { this.l2CacheDir = l2CacheDir; }

    public int getRateLimitWindowSeconds() { return rateLimitWindowSeconds; }
    public void setRateLimitWindowSeconds(int rateLimitWindowSeconds) { this.rateLimitWindowSeconds = rateLimitWindowSeconds; }

    public int getRateLimitMaxRequests() { return rateLimitMaxRequests; }
    public void setRateLimitMaxRequests(int rateLimitMaxRequests) { this.rateLimitMaxRequests = rateLimitMaxRequests; }

    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }

    public int getReadTimeoutMs() { return readTimeoutMs; }
    public void setReadTimeoutMs(int readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }

    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }

    public int getCircuitBreakerFailureThreshold() { return circuitBreakerFailureThreshold; }
    public void setCircuitBreakerFailureThreshold(int circuitBreakerFailureThreshold) { this.circuitBreakerFailureThreshold = circuitBreakerFailureThreshold; }

    public long getCircuitBreakerOpenSeconds() { return circuitBreakerOpenSeconds; }
    public void setCircuitBreakerOpenSeconds(long circuitBreakerOpenSeconds) { this.circuitBreakerOpenSeconds = circuitBreakerOpenSeconds; }

    public int getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }

    public String getGeminiBaseUrl() { return geminiBaseUrl; }
    public void setGeminiBaseUrl(String geminiBaseUrl) { this.geminiBaseUrl = geminiBaseUrl; }

    public String getGeminiModel() { return geminiModel; }
    public void setGeminiModel(String geminiModel) { this.geminiModel = geminiModel; }

    public boolean isWindowsRegistryFallback() { return windowsRegistryFallback; }
    public void setWindowsRegistryFallback(boolean windowsRegistryFallback) { this.windowsRegistryFallback = windowsRegistryFallback; }
}
