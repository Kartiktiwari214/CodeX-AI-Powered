package com.codex.compiler.client;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.config.RestClientConfig;
import com.codex.compiler.exception.Judge0ApiException;
import com.codex.compiler.util.LanguageMapper;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.util.List;

/**
 * Low-level HTTP client encapsulating all REST communication with Judge0 Community Edition,
 * supporting primary local Docker Judge0 with optional automatic failover to a configured fallback CE endpoint.
 */
@Component
public class Judge0Client {

    private static final Logger log = LoggerFactory.getLogger(Judge0Client.class);

    public enum EngineTarget {
        PRIMARY,
        FALLBACK
    }

    public record LanguagesFetchResult(
            List<LanguageMapper.RawJudge0Language> languages,
            EngineTarget target,
            String targetUrl
    ) {
    }

    public record SubmissionCreateResult(String token, EngineTarget target) {
    }

    public record Judge0SubmissionPayload(
            @JsonProperty("language_id") Integer languageId,
            @JsonProperty("source_code") String sourceCode,
            @JsonProperty("stdin") String stdin,
            @JsonProperty("cpu_time_limit") Double cpuTimeLimit,
            @JsonProperty("wall_time_limit") Double wallTimeLimit,
            @JsonProperty("memory_limit") Integer memoryLimit,
            @JsonProperty("max_file_size") Integer maxFileSize,
            @JsonProperty("enable_network") Boolean enableNetwork,
            @JsonProperty("redirect_stderr_to_stdout") Boolean redirectStderrToStdout
    ) {
    }

    public record Judge0TokenResponse(String token) {
    }

    public record Judge0StatusResponse(Integer id, String description) {
    }

    public record Judge0SubmissionResult(
            String token,
            String stdout,
            String stderr,
            @JsonProperty("compile_output") String compileOutput,
            String message,
            String time,
            Integer memory,
            Judge0StatusResponse status
    ) {
    }

    private static final ParameterizedTypeReference<List<LanguageMapper.RawJudge0Language>> LANGUAGES_LIST_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient primaryClient;
    private final RestClientConfig.FallbackJudge0Target fallbackTarget;
    private final String primaryBaseUrl;

    public Judge0Client(
            RestClient judge0RestClient,
            RestClientConfig.FallbackJudge0Target fallbackJudge0Target,
            CompilerProperties properties) {
        this.primaryClient = judge0RestClient;
        this.fallbackTarget = fallbackJudge0Target;
        this.primaryBaseUrl = properties.getJudge0().getBaseUrl().trim().replaceAll("/+$", "");
    }

    public LanguagesFetchResult fetchLanguages() {
        try {
            List<LanguageMapper.RawJudge0Language> languages = executeFetchLanguages(primaryClient);
            return new LanguagesFetchResult(languages, EngineTarget.PRIMARY, primaryBaseUrl);
        } catch (ResourceAccessException primaryEx) {
            if (fallbackTarget.isConfigured()) {
                log.warn("Primary Judge0 at {} unreachable ({}); trying fallback endpoint {}",
                        primaryBaseUrl, primaryEx.getMessage(), fallbackTarget.baseUrl());
                try {
                    List<LanguageMapper.RawJudge0Language> languages =
                            executeFetchLanguages(fallbackTarget.restClient());
                    return new LanguagesFetchResult(languages, EngineTarget.FALLBACK, fallbackTarget.baseUrl());
                } catch (ResourceAccessException fallbackEx) {
                    throw translateResourceAccessException(fallbackEx);
                } catch (HttpStatusCodeException fallbackHttpEx) {
                    throw translateHttpStatusException(fallbackHttpEx,
                            "Failed to retrieve languages from fallback Judge0");
                } catch (RestClientException fallbackClientEx) {
                    throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                            "Unexpected response while fetching languages from fallback Judge0.", fallbackClientEx);
                }
            }
            throw translateResourceAccessException(primaryEx);
        } catch (HttpStatusCodeException ex) {
            throw translateHttpStatusException(ex, "Failed to retrieve languages from Judge0");
        } catch (RestClientException ex) {
            throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                    "Unexpected response while fetching languages from Judge0.", ex);
        }
    }

    public SubmissionCreateResult createSubmission(Judge0SubmissionPayload payload, EngineTarget preferredTarget) {
        if (payload == null) {
            throw new IllegalArgumentException("Judge0 submission payload must not be null");
        }
        EngineTarget effectiveTarget = (preferredTarget == EngineTarget.FALLBACK && fallbackTarget.isConfigured())
                ? EngineTarget.FALLBACK
                : EngineTarget.PRIMARY;

        RestClient chosenClient = effectiveTarget == EngineTarget.FALLBACK
                ? fallbackTarget.restClient()
                : primaryClient;

        try {
            String token = executeCreateSubmission(chosenClient, payload);
            return new SubmissionCreateResult(token, effectiveTarget);
        } catch (ResourceAccessException ex) {
            if (effectiveTarget == EngineTarget.PRIMARY && fallbackTarget.isConfigured()) {
                log.warn("Primary Judge0 unreachable during submission; retrying on fallback {}",
                        fallbackTarget.baseUrl());
                try {
                    String token = executeCreateSubmission(fallbackTarget.restClient(), payload);
                    return new SubmissionCreateResult(token, EngineTarget.FALLBACK);
                } catch (ResourceAccessException fallbackEx) {
                    throw translateResourceAccessException(fallbackEx);
                } catch (HttpStatusCodeException fallbackHttpEx) {
                    throw translateHttpStatusException(fallbackHttpEx,
                            "Fallback Judge0 rejected the code execution submission");
                } catch (Judge0ApiException fallbackApiEx) {
                    throw fallbackApiEx;
                } catch (RestClientException fallbackClientEx) {
                    throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                            "Unexpected error while submitting code to fallback Judge0.", fallbackClientEx);
                }
            }
            throw translateResourceAccessException(ex);
        } catch (HttpStatusCodeException ex) {
            throw translateHttpStatusException(ex, "Judge0 rejected the code execution submission");
        } catch (Judge0ApiException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                    "Unexpected error while submitting code to Judge0.", ex);
        }
    }

    public SubmissionCreateResult createSubmissionWithPayload(Judge0SubmissionPayload payload, EngineTarget preferredTarget) {
        return createSubmission(payload, preferredTarget);
    }

    public Judge0SubmissionResult getSubmissionResult(String token, EngineTarget target) {
        return getSubmissionResult(token, target, false);
    }

    public Judge0SubmissionResult getSubmissionResult(String token,
                                                        EngineTarget target,
                                                        boolean allowFallbackOnUnreachable) {
        EngineTarget effectiveTarget = (target == EngineTarget.FALLBACK && fallbackTarget.isConfigured())
                ? EngineTarget.FALLBACK
                : EngineTarget.PRIMARY;
        RestClient client = effectiveTarget == EngineTarget.FALLBACK
                ? fallbackTarget.restClient()
                : primaryClient;
        try {
            return executeGetSubmissionResult(client, token);
        } catch (ResourceAccessException ex) {
            if (allowFallbackOnUnreachable && effectiveTarget == EngineTarget.PRIMARY && fallbackTarget.isConfigured()) {
                log.warn("Primary Judge0 unreachable while polling token {}; retrying on fallback {}",
                        token, fallbackTarget.baseUrl());
                try {
                    return executeGetSubmissionResult(fallbackTarget.restClient(), token);
                } catch (ResourceAccessException fallbackEx) {
                    throw translateResourceAccessException(fallbackEx);
                } catch (HttpStatusCodeException fallbackHttpEx) {
                    if (fallbackHttpEx.getStatusCode() == HttpStatus.NOT_FOUND) {
                        throw new Judge0ApiException(HttpStatus.NOT_FOUND, "SUBMISSION_NOT_FOUND",
                                "Submission token was not found or has expired on Judge0.", fallbackHttpEx);
                    }
                    throw translateHttpStatusException(fallbackHttpEx, "Failed to fetch submission result from fallback Judge0");
                } catch (Judge0ApiException fallbackApiEx) {
                    throw fallbackApiEx;
                } catch (RestClientException fallbackClientEx) {
                    throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                            "Unexpected error while retrieving execution result from fallback Judge0.", fallbackClientEx);
                }
            }
            throw translateResourceAccessException(ex);
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw new Judge0ApiException(HttpStatus.NOT_FOUND, "SUBMISSION_NOT_FOUND",
                        "Submission token was not found or has expired on Judge0.", ex);
            }
            throw translateHttpStatusException(ex, "Failed to fetch submission result from Judge0");
        } catch (Judge0ApiException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_CLIENT_ERROR",
                    "Unexpected error while retrieving execution result from Judge0.", ex);
        }
    }

    private Judge0SubmissionResult executeGetSubmissionResult(RestClient client, String token) {
        Judge0SubmissionResult result = client.get()
                .uri("/submissions/{token}?base64_encoded=false", token)
                .retrieve()
                .body(Judge0SubmissionResult.class);
        if (result == null) {
            throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_INVALID_RESPONSE",
                    "Judge0 returned an empty submission result.");
        }
        return result;
    }

    private List<LanguageMapper.RawJudge0Language> executeFetchLanguages(RestClient client) {
        List<LanguageMapper.RawJudge0Language> languages = client.get()
                .uri("/languages")
                .retrieve()
                .body(LANGUAGES_LIST_TYPE);
        return languages != null ? languages : List.of();
    }

    private String executeCreateSubmission(RestClient client, Judge0SubmissionPayload payload) {
        Judge0TokenResponse response = client.post()
                .uri("/submissions?base64_encoded=false&wait=false")
                .body(payload)
                .retrieve()
                .body(Judge0TokenResponse.class);
        if (response == null || response.token() == null || response.token().isBlank()) {
            throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_INVALID_RESPONSE",
                    "Judge0 did not return a valid submission token.");
        }
        return response.token().trim();
    }

    private Judge0ApiException translateResourceAccessException(ResourceAccessException ex) {
        if (hasCause(ex, SocketTimeoutException.class)) {
            return new Judge0ApiException(HttpStatus.GATEWAY_TIMEOUT, "JUDGE0_TIMEOUT",
                    "Judge0 execution engine timed out while responding.", ex);
        }
        return new Judge0ApiException(HttpStatus.SERVICE_UNAVAILABLE, "JUDGE0_UNAVAILABLE",
                "Judge0 execution engine is unreachable at " + primaryBaseUrl
                        + ". Start judge0-local or verify JUDGE0_BASE_URL.", ex);
    }

    private Judge0ApiException translateHttpStatusException(HttpStatusCodeException ex, String context) {
        int code = ex.getStatusCode().value();
        if (code == 401 || code == 403) {
            return new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_AUTH_ERROR",
                    context + " (upstream authentication rejected).", ex);
        }
        if (code == 429) {
            return new Judge0ApiException(HttpStatus.TOO_MANY_REQUESTS, "JUDGE0_RATE_LIMITED",
                    "Judge0 execution engine is currently rate-limiting requests. Please retry shortly.", ex);
        }
        if (code >= 400 && code < 500) {
            return new Judge0ApiException(HttpStatus.BAD_REQUEST, "JUDGE0_BAD_REQUEST",
                    context + " (status " + code + ").", ex);
        }
        return new Judge0ApiException(HttpStatus.BAD_GATEWAY, "JUDGE0_UPSTREAM_ERROR",
                context + " (upstream status " + code + ").", ex);
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
