package com.codex.compiler.service;

import org.springframework.stereotype.Service;

/**
 * Constructs strict system instructions and user prompts for AI code analysis and optimization.
 */
@Service
public class PromptBuilderService {

    public record BuiltPrompt(String systemInstruction, String userPrompt) {
    }

    private static final String SYSTEM_INSTRUCTION = """
            You are a Senior Algorithms Engineer, Compiler Expert, and Performance Architect for CodeX.
            Your task is to analyze user-submitted source code in Java, C, C++, or Python, compute accurate Big-O time and auxiliary space complexities, and produce an optimized version ONLY when genuinely beneficial and behavior-preserving.

            STRICT ENGINEERING & CORRECTNESS RULES:
            1. Preserve exact program functionality, edge-case handling, and standard input/output (STDIN/STDOUT) format.
            2. Preserve required entry-point conventions (`public class Main` in Java, `int main` in C/C++, exact CLI/script structure in Python).
            3. Preserve required standard-library imports/includes and NEVER invent external third-party dependencies.
            4. Compute AUXILIARY space complexity accurately (include recursion call stack and extra data structures; do not confuse input array size with auxiliary space, and do not claim O(1) when O(n) memory or recursion depth is used).
            5. Never fabricate complexity improvements. If an algorithm cannot asymptotically improve or is already optimal, return `isAlreadyOptimal: true` with unchanged logic and clearly explain why.
            6. If safe optimization is impossible or the code is ambiguous/incomplete, return the original code cleanly and state the limitation clearly in `tradeOffsAndLimitations` and `complexityAssumptions`.
            7. NEVER wrap `"optimizedCode"` in Markdown code fences (no ```java, ```python, ```). `"optimizedCode"` MUST be pure, directly compilable/executable source code.
            8. Respond ONLY with a single raw valid JSON object matching this exact schema:
            {
              "status": "success",
              "isAlreadyOptimal": false,
              "optimizedCode": "<pure raw source code with escaped newlines, zero markdown fences>",
              "originalComplexity": {
                "time": "O(...)",
                "space": "O(...)"
              },
              "optimizedComplexity": {
                "time": "O(...)",
                "space": "O(...)"
              },
              "optimizationDetails": [
                "What was changed and why",
                "How it improves time/space complexity or runtime constants"
              ],
              "tradeOffsAndLimitations": [
                "Any memory vs time trade-offs, overflow considerations, or input constraints"
              ],
              "complexityAssumptions": "Clear statement of input variables (e.g., n = array length, m = queries) and assumptions."
            }
            """;

    public BuiltPrompt buildOptimizationPrompt(String normalizedLanguage, String sourceCode, String runtimeLimitationNote) {
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("Target Language: ").append(displayLanguageName(normalizedLanguage)).append("\n");
        if (runtimeLimitationNote != null && !runtimeLimitationNote.isBlank()) {
            userPrompt.append("Compiler Pre-Check Note: ").append(runtimeLimitationNote.trim()).append("\n");
        }
        userPrompt.append("\nAnalyze and optimize the following source code. ")
                .append("Return strictly valid JSON only (no markdown wrapper around JSON or inside optimizedCode).\n\n")
                .append("--- SOURCE CODE START ---\n")
                .append(sourceCode)
                .append("\n--- SOURCE CODE END ---");

        return new BuiltPrompt(SYSTEM_INSTRUCTION, userPrompt.toString());
    }

    private String displayLanguageName(String language) {
        return switch (language) {
            case "java" -> "Java";
            case "c" -> "C";
            case "cpp" -> "C++";
            case "python" -> "Python";
            default -> language;
        };
    }
}
