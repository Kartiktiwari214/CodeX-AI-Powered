package com.codex.compiler.util;

import com.codex.compiler.dto.LanguageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dynamically maps Judge0 `/languages` responses to CodeX's supported languages,
 * Monaco Editor modes, file extensions, and starter templates without hardcoding Judge0 IDs.
 */
@Component
public class LanguageMapper {

    private static final Logger log = LoggerFactory.getLogger(LanguageMapper.class);

    public record RawJudge0Language(Integer id, String name) {
    }

    public record MappedCatalog(
            List<LanguageResponse> orderedLanguages,
            Map<Integer, LanguageResponse> byId,
            Set<Integer> supportedIds
    ) {
    }

    private record LanguageSpec(
            String key,
            String displayName,
            String monacoLanguage,
            String fileExtension,
            String starterCode
    ) {
    }

    private record ScoredCandidate(int score, LanguageResponse response) {
    }

    private final List<LanguageSpec> orderedSpecs;

    public LanguageMapper() {
        List<LanguageSpec> specs = new ArrayList<>();
        specs.add(new LanguageSpec(
                "c",
                "C",
                "c",
                "c",
                """
                #include <stdio.h>

                int main(void) {
                    printf("Hello from CodeX with kartik (C)!\\n");
                    return 0;
                }
                """
        ));
        specs.add(new LanguageSpec(
                "cpp",
                "C++",
                "cpp",
                "cpp",
                """
                #include <iostream>

                int main() {
                    std::cout << "Hello from CodeX with kartik (C++)!" << std::endl;
                    return 0;
                }
                """
        ));
        specs.add(new LanguageSpec(
                "java",
                "Java",
                "java",
                "java",
                """
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello from CodeX with kartik (Java)!");
                    }
                }
                """
        ));
        specs.add(new LanguageSpec(
                "python",
                "Python",
                "python",
                "py",
                """
                print("Hello from CodeX with kartik (Python)!")
                """
        ));
        specs.add(new LanguageSpec(
                "javascript",
                "JavaScript",
                "javascript",
                "js",
                """
                console.log("Hello from CodeX with kartik (JavaScript)!");
                """
        ));
        specs.add(new LanguageSpec(
                "csharp",
                "C#",
                "csharp",
                "cs",
                """
                using System;

                public class Program {
                    public static void Main() {
                        Console.WriteLine("Hello from CodeX with kartik (C#)!");
                    }
                }
                """
        ));
        specs.add(new LanguageSpec(
                "php",
                "PHP",
                "php",
                "php",
                """
                <?php
                echo "Hello from CodeX with kartik (PHP)!\\n";
                """
        ));
        specs.add(new LanguageSpec(
                "go",
                "Go",
                "go",
                "go",
                """
                package main

                import "fmt"

                func main() {
                    fmt.Println("Hello from CodeX with kartik (Go)!")
                }
                """
        ));
        specs.add(new LanguageSpec(
                "ruby",
                "Ruby",
                "ruby",
                "rb",
                """
                puts "Hello from CodeX with kartik (Ruby)!"
                """
        ));
        specs.add(new LanguageSpec(
                "typescript",
                "TypeScript",
                "typescript",
                "ts",
                """
                const greeting: string = "Hello from CodeX with kartik (TypeScript)!";
                console.log(greeting);
                """
        ));
        specs.add(new LanguageSpec(
                "rust",
                "Rust",
                "rust",
                "rs",
                """
                fn main() {
                    println!("Hello from CodeX with kartik (Rust)!");
                }
                """
        ));
        specs.add(new LanguageSpec(
                "kotlin",
                "Kotlin",
                "kotlin",
                "kt",
                """
                fun main() {
                    println("Hello from CodeX with kartik (Kotlin)!")
                }
                """
        ));
        specs.add(new LanguageSpec(
                "swift",
                "Swift",
                "swift",
                "swift",
                """
                print("Hello from CodeX with kartik (Swift)!")
                """
        ));
        specs.add(new LanguageSpec(
                "bash",
                "Bash",
                "shell",
                "sh",
                """
                echo "Hello from CodeX with kartik (Bash)!"
                """
        ));
        specs.add(new LanguageSpec(
                "sql",
                "SQL",
                "sql",
                "sql",
                """
                SELECT 'Hello from CodeX with kartik (SQL)!' AS message;
                """
        ));
        specs.add(new LanguageSpec(
                "dart",
                "Dart",
                "dart",
                "dart",
                """
                void main() {
                  print('Hello from CodeX with kartik (Dart)!');
                }
                """
        ));
        specs.add(new LanguageSpec(
                "scala",
                "Scala",
                "scala",
                "scala",
                """
                object Main extends App {
                  println("Hello from CodeX with kartik (Scala)!")
                }
                """
        ));
        specs.add(new LanguageSpec(
                "r",
                "R",
                "r",
                "r",
                """
                cat("Hello from CodeX with kartik (R)!\\n")
                """
        ));
        specs.add(new LanguageSpec(
                "perl",
                "Perl",
                "perl",
                "pl",
                """
                print "Hello from CodeX with kartik (Perl)!\\n";
                """
        ));
        specs.add(new LanguageSpec(
                "lua",
                "Lua",
                "lua",
                "lua",
                """
                print("Hello from CodeX with kartik (Lua)!")
                """
        ));
        this.orderedSpecs = List.copyOf(specs);
    }

    /**
     * Converts raw Judge0 language entries into deterministic CodeX collections:
     * - HashSet for duplicate ID detection and O(1) validation
     * - HashMap for O(1) language lookup by dynamic Judge0 ID
     * - ArrayList preserving display order
     */
    public MappedCatalog mapCatalog(List<RawJudge0Language> rawLanguages) {
        if (rawLanguages == null || rawLanguages.isEmpty()) {
            return new MappedCatalog(List.of(), Map.of(), Set.of());
        }

        Set<Integer> seenRawIds = new HashSet<>();
        Map<String, ScoredCandidate> bestByKey = new HashMap<>();
        Map<String, LanguageSpec> specsByKey = new HashMap<>();
        for (LanguageSpec spec : orderedSpecs) {
            specsByKey.put(spec.key(), spec);
        }

        for (RawJudge0Language raw : rawLanguages) {
            if (raw == null || raw.id() == null || raw.id() <= 0 || raw.name() == null || raw.name().isBlank()) {
                continue;
            }
            if (!seenRawIds.add(raw.id())) {
                log.debug("Duplicate Judge0 language ID detected and skipped: {}", raw.id());
                continue;
            }

            String matchedKey = classifyLanguageKey(raw.name());
            if (matchedKey == null) {
                continue;
            }

            LanguageSpec spec = specsByKey.get(matchedKey);
            int score = scoreCandidate(matchedKey, raw.name(), raw.id());
            LanguageResponse mapped = new LanguageResponse(
                    raw.id(),
                    raw.name().trim(),
                    spec.key(),
                    spec.displayName(),
                    spec.monacoLanguage(),
                    spec.fileExtension(),
                    spec.starterCode()
            );

            ScoredCandidate currentBest = bestByKey.get(matchedKey);
            if (currentBest == null || score > currentBest.score()) {
                bestByKey.put(matchedKey, new ScoredCandidate(score, mapped));
            }
        }

        ArrayList<LanguageResponse> ordered = new ArrayList<>(orderedSpecs.size());
        HashMap<Integer, LanguageResponse> byId = new HashMap<>();
        HashSet<Integer> supportedIds = new HashSet<>();

        for (LanguageSpec spec : orderedSpecs) {
            ScoredCandidate candidate = bestByKey.get(spec.key());
            if (candidate != null) {
                LanguageResponse response = candidate.response();
                ordered.add(response);
                byId.put(response.id(), response);
                supportedIds.add(response.id());
            }
        }

        return new MappedCatalog(List.copyOf(ordered), Map.copyOf(byId), Set.copyOf(supportedIds));
    }

    private String classifyLanguageKey(String rawName) {
        String lower = rawName.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("c++ (") || lower.equals("c++")) {
            return "cpp";
        }
        if (lower.startsWith("c# (") || lower.equals("c#")) {
            return "csharp";
        }
        if (lower.startsWith("c (") || lower.equals("c")) {
            return "c";
        }
        if (lower.startsWith("javascript (") || lower.equals("javascript")) {
            return "javascript";
        }
        if (lower.startsWith("java (") || lower.equals("java")) {
            return "java";
        }
        if (lower.startsWith("python (") || lower.startsWith("python 3")) {
            return "python";
        }
        if (lower.startsWith("php (") || lower.equals("php")) {
            return "php";
        }
        if (lower.startsWith("go (") || lower.equals("go")) {
            return "go";
        }
        if (lower.startsWith("ruby (") || lower.equals("ruby")) {
            return "ruby";
        }
        if (lower.startsWith("typescript (") || lower.equals("typescript")) {
            return "typescript";
        }
        if (lower.startsWith("rust (") || lower.equals("rust")) {
            return "rust";
        }
        if (lower.startsWith("kotlin (") || lower.equals("kotlin")) {
            return "kotlin";
        }
        if (lower.startsWith("swift (") || lower.equals("swift")) {
            return "swift";
        }
        if (lower.startsWith("bash (") || lower.equals("bash")) {
            return "bash";
        }
        if (lower.startsWith("sql (") || lower.equals("sql")) {
            return "sql";
        }
        if (lower.startsWith("dart (") || lower.equals("dart")) {
            return "dart";
        }
        if (lower.startsWith("scala (") || lower.equals("scala")) {
            return "scala";
        }
        if (lower.startsWith("r (") || lower.equals("r")) {
            return "r";
        }
        if (lower.startsWith("perl (") || lower.equals("perl")) {
            return "perl";
        }
        if (lower.startsWith("lua (") || lower.equals("lua")) {
            return "lua";
        }
        return null;
    }

    private int scoreCandidate(String key, String rawName, int id) {
        String lower = rawName.toLowerCase(Locale.ROOT);
        int score = id;
        if ("python".equals(key)) {
            if (lower.contains("(3.") || lower.contains("python 3")) {
                score += 10_000;
            } else if (lower.contains("(2.")) {
                score -= 10_000;
            }
        }
        if (("c".equals(key) || "cpp".equals(key)) && lower.contains("gcc")) {
            score += 5_000;
        }
        if ("javascript".equals(key) && lower.contains("node.js")) {
            score += 5_000;
        }
        return score;
    }
}
