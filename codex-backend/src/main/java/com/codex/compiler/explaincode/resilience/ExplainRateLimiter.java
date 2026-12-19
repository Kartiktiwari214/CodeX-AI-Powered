package com.codex.compiler.explaincode.resilience;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.exception.RateLimitExceededException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-IP sliding-window rate limiter invoked only when an explanation is NOT served from cache.
 */
@Component
public class ExplainRateLimiter {

    private final ExplainCodeProperties properties;
    private final ConcurrentHashMap<String, Deque<Instant>> windows = new ConcurrentHashMap<>();

    public ExplainRateLimiter(ExplainCodeProperties properties) {
        this.properties = properties;
    }

    public void checkAndAcquire(String clientIpHash) {
        String key = (clientIpHash == null || clientIpHash.isBlank()) ? "local" : clientIpHash;
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(Math.max(5, properties.getRateLimitWindowSeconds()));
        int maxRequests = Math.max(1, properties.getRateLimitMaxRequests());

        Deque<Instant> timestamps = windows.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.removeFirst();
            }
            if (timestamps.size() >= maxRequests) {
                throw new RateLimitExceededException(
                        "Explain Code rate limit exceeded (" + maxRequests
                                + " requests per " + properties.getRateLimitWindowSeconds()
                                + "s). Please wait before requesting a new explanation.");
            }
            timestamps.addLast(now);
        }

        if (windows.size() > 512) {
            evictStale(cutoff);
        }
    }

    private void evictStale(Instant cutoff) {
        Iterator<Map.Entry<String, Deque<Instant>>> it = windows.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Instant> q = it.next().getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) {
                    q.removeFirst();
                }
                if (q.isEmpty()) {
                    it.remove();
                }
            }
        }
    }
}
