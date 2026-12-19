package com.codex.compiler.explaincode.cache;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.dto.ExplainCodeResponse;
import com.codex.compiler.explaincode.entity.CodeExplanationEntity;
import com.codex.compiler.explaincode.repository.CodeExplanationRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Two-level explanation cache (L1 bounded LRU in-memory + L2 persistent JSON store)
 * with single-flight coalescing for identical concurrent uncached requests.
 */
@Service
public class ExplanationCacheService {

    private final ExplainCodeProperties properties;
    private final CodeExplanationRepository repository;
    private final Map<String, CodeExplanationEntity> l1Cache;
    private final ConcurrentHashMap<String, CompletableFuture<ExplainCodeResponse>> inFlight = new ConcurrentHashMap<>();

    public ExplanationCacheService(
            ExplainCodeProperties properties,
            CodeExplanationRepository repository) {
        this.properties = properties;
        this.repository = repository;
        int initialCap = Math.min(64, Math.max(16, properties.getL1MaxEntries()));
        this.l1Cache = Collections.synchronizedMap(new LinkedHashMap<>(initialCap, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CodeExplanationEntity> eldest) {
                return size() > Math.max(1, properties.getL1MaxEntries());
            }
        });
    }

    public Optional<ExplainCodeResponse> get(String cacheKey) {
        Instant now = Instant.now();
        CodeExplanationEntity l1 = l1Cache.get(cacheKey);
        if (l1 != null) {
            if (!l1.isExpired(now) && l1.response() != null) {
                return Optional.of(l1.response().withCacheHit(true));
            }
            l1Cache.remove(cacheKey);
        }

        Optional<CodeExplanationEntity> l2Opt = repository.findByCodeHash(cacheKey);
        if (l2Opt.isPresent()) {
            CodeExplanationEntity l2 = l2Opt.get();
            if (!l2.isExpired(now) && l2.response() != null) {
                l1Cache.put(cacheKey, l2);
                return Optional.of(l2.response().withCacheHit(true));
            }
            repository.deleteByCodeHash(cacheKey);
        }
        return Optional.empty();
    }

    public void put(String cacheKey, ExplainCodeResponse response) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(properties.getCacheTtlSeconds());
        CodeExplanationEntity entity = new CodeExplanationEntity(
                response.explanationId(),
                cacheKey,
                response.language(),
                response.difficultyLevel(),
                response.responseLanguage(),
                response.withCacheHit(false),
                response.modelName(),
                response.tokensUsed(),
                response.latencyMs(),
                now,
                expiresAt
        );
        l1Cache.put(cacheKey, entity);
        repository.save(entity);
    }

    /**
     * Executes loader once for concurrent callers sharing the exact same cache key.
     * Secondary waiters receive the same generated response with {@code cacheHit = true}.
     */
    public ExplainCodeResponse computeSingleFlight(String cacheKey, Supplier<ExplainCodeResponse> loader) {
        CompletableFuture<ExplainCodeResponse> created = new CompletableFuture<>();
        CompletableFuture<ExplainCodeResponse> existing = inFlight.putIfAbsent(cacheKey, created);
        if (existing != null) {
            try {
                return existing.join().withCacheHit(true);
            } catch (CompletionException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof RuntimeException re) {
                    throw re;
                }
                throw ex;
            }
        }

        try {
            ExplainCodeResponse generated = loader.get();
            put(cacheKey, generated);
            created.complete(generated);
            return generated;
        } catch (Throwable ex) {
            created.completeExceptionally(ex);
            if (ex instanceof RuntimeException re) {
                throw re;
            }
            throw new RuntimeException(ex);
        } finally {
            inFlight.remove(cacheKey, created);
        }
    }

    public int l1Size() {
        return l1Cache.size();
    }
}
