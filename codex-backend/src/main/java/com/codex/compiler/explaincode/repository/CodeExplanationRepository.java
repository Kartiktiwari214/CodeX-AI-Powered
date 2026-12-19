package com.codex.compiler.explaincode.repository;

import com.codex.compiler.explaincode.config.ExplainCodeProperties;
import com.codex.compiler.explaincode.entity.CodeExplanationEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * File-backed L2 cache repository keyed by SHA-256 hash.
 * Uses atomic temp-file replacement to prevent partial or duplicate records.
 */
@Repository
public class CodeExplanationRepository {

    private static final Logger log = LoggerFactory.getLogger(CodeExplanationRepository.class);

    private final ExplainCodeProperties properties;
    private final ObjectMapper objectMapper;

    public CodeExplanationRepository(ExplainCodeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public Optional<CodeExplanationEntity> findByCodeHash(String codeHash) {
        if (!properties.isL2FileCacheEnabled() || codeHash == null || codeHash.isBlank()) {
            return Optional.empty();
        }
        Path target = resolveEntryPath(codeHash);
        if (!Files.exists(target)) {
            return Optional.empty();
        }
        try {
            CodeExplanationEntity entity = objectMapper.readValue(target.toFile(), CodeExplanationEntity.class);
            return Optional.ofNullable(entity);
        } catch (IOException ex) {
            log.warn("Failed to read L2 explanation cache entry {}: {}", codeHash, ex.getMessage());
            return Optional.empty();
        }
    }

    public void save(CodeExplanationEntity entity) {
        if (!properties.isL2FileCacheEnabled() || entity == null || entity.codeHash() == null) {
            return;
        }
        Path dir = Path.of(properties.getL2CacheDir()).toAbsolutePath().normalize();
        Path target = resolveEntryPath(entity.codeHash());
        try {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, entity.codeHash() + ".", ".tmp");
            objectMapper.writeValue(tmp.toFile(), entity);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            log.warn("Failed to persist L2 explanation cache entry {}: {}", entity.codeHash(), ex.getMessage());
        }
    }

    public void deleteByCodeHash(String codeHash) {
        if (!properties.isL2FileCacheEnabled() || codeHash == null) {
            return;
        }
        try {
            Files.deleteIfExists(resolveEntryPath(codeHash));
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    private Path resolveEntryPath(String codeHash) {
        String safeHash = codeHash.replaceAll("[^a-fA-F0-9]", "");
        return Path.of(properties.getL2CacheDir()).toAbsolutePath().normalize().resolve(safeHash + ".json");
    }
}
