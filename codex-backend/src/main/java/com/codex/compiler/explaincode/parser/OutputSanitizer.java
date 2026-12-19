package com.codex.compiler.explaincode.parser;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Sanitizes LLM output text to prevent HTML/JavaScript injection and detects possible secrets in input code.
 */
@Component
public class OutputSanitizer {

    private static final Pattern SCRIPT_BLOCK = Pattern.compile("(?is)<script[^>]*>.*?</script>");
    private static final Pattern STYLE_BLOCK = Pattern.compile("(?is)<style[^>]*>.*?</style>");
    private static final Pattern DANGEROUS_HTML_TAG = Pattern.compile(
            "(?is)</?(?:script|iframe|object|embed|svg|math|img|style|link|meta|form|input|button|textarea|select|video|audio|source|body|head|html|a|div|span|p|br|hr|table|tr|td|th|ul|ol|li|h[1-6]|b|i|u|strong|em)\\b[^>]*>");
    private static final Pattern JS_PROTOCOL = Pattern.compile("(?i)javascript\\s*:");
    private static final Pattern INLINE_HANDLER = Pattern.compile("(?i)\\bon[a-z]+\\s*=");

    private static final List<Pattern> SECRET_PATTERNS = List.of(
            Pattern.compile("AIza[0-9A-Za-z\\-_]{20,}"),
            Pattern.compile("sk-[0-9A-Za-z\\-_]{20,}"),
            Pattern.compile("AKIA[0-9A-Z]{16}"),
            Pattern.compile("gh[pousr]_[0-9A-Za-z]{20,}"),
            Pattern.compile("-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"),
            Pattern.compile("(?i)(api[_-]?key|secret[_-]?key|password|access[_-]?token)\\s*[:=]\\s*['\"][^'\"]{8,}['\"]")
    );

    public String sanitizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = SCRIPT_BLOCK.matcher(raw).replaceAll("");
        cleaned = STYLE_BLOCK.matcher(cleaned).replaceAll("");
        cleaned = DANGEROUS_HTML_TAG.matcher(cleaned).replaceAll("");
        cleaned = JS_PROTOCOL.matcher(cleaned).replaceAll("");
        cleaned = INLINE_HANDLER.matcher(cleaned).replaceAll("");
        return cleaned.trim();
    }

    public boolean containsPotentialSecret(String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            return false;
        }
        for (Pattern pattern : SECRET_PATTERNS) {
            if (pattern.matcher(sourceCode).find()) {
                return true;
            }
        }
        return false;
    }
}
