package com.codex.compiler.service;

import com.codex.compiler.client.Judge0Client;
import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.dto.LanguageResponse;
import com.codex.compiler.exception.Judge0ApiException;
import com.codex.compiler.util.LanguageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Provides cached access to programming languages supported by the active Judge0 instance.
 */
@Service
public class LanguageService {

    private static final Logger log = LoggerFactory.getLogger(LanguageService.class);

    public record ResolvedLanguage(LanguageResponse language, Judge0Client.EngineTarget engineTarget) {
    }

    private record CachedCatalog(
            LanguageMapper.MappedCatalog catalog,
            Judge0Client.EngineTarget engineTarget,
            Instant expiresAt
    ) {
        boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }

    private final Judge0ClientService judge0ClientService;
    private final LanguageMapper languageMapper;
    private final CompilerProperties properties;
    private final Object refreshLock = new Object();

    private volatile CachedCatalog cachedCatalog;

    public LanguageService(
            Judge0ClientService judge0ClientService,
            LanguageMapper languageMapper,
            CompilerProperties properties) {
        this.judge0ClientService = judge0ClientService;
        this.languageMapper = languageMapper;
        this.properties = properties;
    }

    public List<LanguageResponse> getSupportedLanguages() {
        return getSupportedLanguages(false);
    }

    public List<LanguageResponse> getSupportedLanguages(boolean forceRefresh) {
        CachedCatalog entry = getOrLoadEntry(forceRefresh);
        return new ArrayList<>(entry.catalog().orderedLanguages());
    }

    public boolean isSupportedLanguage(Integer languageId) {
        if (languageId == null) {
            return false;
        }
        return getOrLoadEntry(false).catalog().supportedIds().contains(languageId);
    }

    public Optional<LanguageResponse> getLanguageById(Integer languageId) {
        if (languageId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(getOrLoadEntry(false).catalog().byId().get(languageId));
    }

    public Optional<ResolvedLanguage> resolveLanguageForExecution(Integer languageId) {
        if (languageId == null) {
            return Optional.empty();
        }
        CachedCatalog entry = getOrLoadEntry(false);
        LanguageResponse lang = entry.catalog().byId().get(languageId);
        if (lang == null) {
            return Optional.empty();
        }
        return Optional.of(new ResolvedLanguage(lang, entry.engineTarget()));
    }

    private CachedCatalog getOrLoadEntry(boolean forceRefresh) {
        CachedCatalog current = cachedCatalog;
        Instant now = Instant.now();
        if (!forceRefresh && current != null && !current.isExpired(now)) {
            return current;
        }

        synchronized (refreshLock) {
            current = cachedCatalog;
            now = Instant.now();
            if (!forceRefresh && current != null && !current.isExpired(now)) {
                return current;
            }

            Judge0Client.LanguagesFetchResult fetchResult = judge0ClientService.fetchRawLanguages();
            LanguageMapper.MappedCatalog mapped = languageMapper.mapCatalog(fetchResult.languages());
            if (mapped.orderedLanguages().isEmpty()) {
                throw new Judge0ApiException(HttpStatus.BAD_GATEWAY, "NO_SUPPORTED_LANGUAGES",
                        "No supported programming languages were returned by the Judge0 instance.");
            }

            long ttlSeconds = properties.getJudge0().getLanguageCacheTtlSeconds();
            CachedCatalog next = new CachedCatalog(mapped, fetchResult.target(), now.plusSeconds(ttlSeconds));
            cachedCatalog = next;
            log.info("Refreshed dynamic Judge0 language catalog ({} at {}) with {} languages (TTL {}s)",
                    fetchResult.target(), fetchResult.targetUrl(), mapped.orderedLanguages().size(), ttlSeconds);
            return next;
        }
    }
}
