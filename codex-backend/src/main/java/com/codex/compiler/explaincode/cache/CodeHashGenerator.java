package com.codex.compiler.explaincode.cache;

import com.codex.compiler.explaincode.dto.DifficultyLevel;
import com.codex.compiler.explaincode.dto.ResponseLanguage;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Generates deterministic SHA-256 cache keys from normalized code and explanation parameters.
 * Does not modify the original source code sent to the LLM.
 */
@Component
public class CodeHashGenerator {

    public String normalizeCodeForHash(String rawCode) {
        if (rawCode == null) {
            return "";
        }
        String unified = rawCode.replace("\r\n", "\n").replace("\r", "\n");
        String[] lines = unified.split("\n", -1);
        StringBuilder out = new StringBuilder(unified.length());
        for (int i = 0; i < lines.length; i++) {
            out.append(stripTrailingWhitespace(lines[i]));
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        return out.toString().stripTrailing();
    }

    public String generateCacheKey(
            String rawCode,
            String normalizedLanguage,
            DifficultyLevel difficultyLevel,
            ResponseLanguage responseLanguage) {
        String normalizedCode = normalizeCodeForHash(rawCode);
        String canonical = normalizedLanguage + "\u001F"
                + difficultyLevel.name() + "\u001F"
                + responseLanguage.name() + "\u001F"
                + normalizedCode;
        return sha256Hex(canonical);
    }

    public String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private String stripTrailingWhitespace(String line) {
        int end = line.length();
        while (end > 0 && Character.isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end);
    }
}
