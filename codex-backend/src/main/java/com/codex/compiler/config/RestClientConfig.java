package com.codex.compiler.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Configures the primary and optional fallback Spring RestClients used for backend-to-Judge0 HTTP calls.
 * API credentials stay strictly on the backend and are only attached to the primary Judge0 endpoint.
 */
@Configuration
public class RestClientConfig {

    public record FallbackJudge0Target(RestClient restClient, String baseUrl) {
        public boolean isConfigured() {
            return restClient != null && StringUtils.hasText(baseUrl);
        }
    }

    public record AiRestClientTarget(RestClient restClient) {
    }

    @Bean
    public RestClient judge0RestClient(RestClient.Builder builder, CompilerProperties properties) {
        CompilerProperties.Judge0 judge0 = properties.getJudge0();
        String normalizedBaseUrl = normalizeBaseUrl(judge0.getBaseUrl());

        RestClient.Builder configured = builder.clone()
                .baseUrl(normalizedBaseUrl)
                .requestFactory(buildRequestFactory(judge0))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);

        if (StringUtils.hasText(judge0.getApiKey())) {
            String headerName = StringUtils.hasText(judge0.getApiKeyHeader())
                    ? judge0.getApiKeyHeader().trim()
                    : "X-Auth-Token";
            configured.defaultHeader(headerName, judge0.getApiKey().trim());
        }

        if (StringUtils.hasText(judge0.getRapidapiHost())) {
            configured.defaultHeader("X-RapidAPI-Host", judge0.getRapidapiHost().trim());
        }

        return configured.build();
    }

    @Bean
    public FallbackJudge0Target fallbackJudge0Target(RestClient.Builder builder, CompilerProperties properties) {
        CompilerProperties.Judge0 judge0 = properties.getJudge0();
        if (!judge0.isFallbackEnabled() || !StringUtils.hasText(judge0.getFallbackBaseUrl())) {
            return new FallbackJudge0Target(null, "");
        }

        String primaryNormalized = normalizeBaseUrl(judge0.getBaseUrl());
        String fallbackNormalized = normalizeBaseUrl(judge0.getFallbackBaseUrl());
        if (fallbackNormalized.equalsIgnoreCase(primaryNormalized)) {
            return new FallbackJudge0Target(null, "");
        }

        RestClient fallbackClient = builder.clone()
                .baseUrl(fallbackNormalized)
                .requestFactory(buildRequestFactory(judge0))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();

        return new FallbackJudge0Target(fallbackClient, fallbackNormalized);
    }

    private SimpleClientHttpRequestFactory buildRequestFactory(CompilerProperties.Judge0 judge0) {
        return buildRequestFactory(judge0.getConnectTimeoutMs(), judge0.getReadTimeoutMs());
    }

    @Bean
    public AiRestClientTarget aiRestClientTarget(RestClient.Builder builder, CompilerProperties properties) {
        CompilerProperties.Ai ai = properties.getAi();
        RestClient aiClient = builder.clone()
                .requestFactory(buildRequestFactory(ai.getConnectTimeoutMs(), ai.getReadTimeoutMs()))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
        return new AiRestClientTarget(aiClient);
    }

    private SimpleClientHttpRequestFactory buildRequestFactory(int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return requestFactory;
    }

    private String normalizeBaseUrl(String rawUrl) {
        return rawUrl == null ? "" : rawUrl.trim().replaceAll("/+$", "");
    }
}
