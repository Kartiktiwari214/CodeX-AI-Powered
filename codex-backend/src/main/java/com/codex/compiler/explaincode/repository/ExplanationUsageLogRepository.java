package com.codex.compiler.explaincode.repository;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.entity.ExplanationUsageLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Append-only JSONL usage log repository storing anonymized IP hashes and cache status.
 */
@Repository
public class ExplanationUsageLogRepository {

    private static final Logger log = LoggerFactory.getLogger(ExplanationUsageLogRepository.class);

    private final ExplainCodeProperties properties;
    private final ObjectMapper objectMapper;
    private final Object writeLock = new Object();

    public ExplanationUsageLogRepository(ExplainCodeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public void append(ExplanationUsageLog entry) {
        if (!properties.isL2FileCacheEnabled() || entry == null) {
            return;
        }
        synchronized (writeLock) {
            try {
                Path dir = Path.of(properties.getL2CacheDir()).toAbsolutePath().normalize();
                Files.createDirectories(dir);
                Path logFile = dir.resolve("usage-logs.jsonl");
                String line = objectMapper.writeValueAsString(entry) + System.lineSeparator();
                Files.writeString(
                        logFile,
                        line,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.APPEND
                );
            } catch (IOException ex) {
                log.debug("Unable to append Explain Code usage log: {}", ex.getMessage());
            }
        }
    }
}
