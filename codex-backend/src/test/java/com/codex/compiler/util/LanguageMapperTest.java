package com.codex.compiler.util;

import com.codex.compiler.dto.LanguageResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageMapperTest {

    private final LanguageMapper mapper = new LanguageMapper();

    @Test
    void mapsSupportedLanguagesDynamicallyAndPrefersModernVersions() {
        List<LanguageMapper.RawJudge0Language> raw = List.of(
                new LanguageMapper.RawJudge0Language(50, "C (GCC 9.2.0)"),
                new LanguageMapper.RawJudge0Language(48, "C (GCC 7.4.0)"),
                new LanguageMapper.RawJudge0Language(54, "C++ (GCC 9.2.0)"),
                new LanguageMapper.RawJudge0Language(62, "Java (OpenJDK 13.0.1)"),
                new LanguageMapper.RawJudge0Language(70, "Python (2.7.17)"),
                new LanguageMapper.RawJudge0Language(71, "Python (3.8.1)"),
                new LanguageMapper.RawJudge0Language(63, "JavaScript (Node.js 12.14.0)"),
                new LanguageMapper.RawJudge0Language(51, "C# (Mono 6.6.0.161)"),
                new LanguageMapper.RawJudge0Language(68, "PHP (7.4.1)"),
                new LanguageMapper.RawJudge0Language(60, "Go (1.13.5)"),
                new LanguageMapper.RawJudge0Language(72, "Ruby (2.7.0)"),
                new LanguageMapper.RawJudge0Language(74, "TypeScript (3.7.4)"),
                new LanguageMapper.RawJudge0Language(73, "Rust (1.40.0)"),
                new LanguageMapper.RawJudge0Language(79, "Objective-C (Clang 7.0.1)"),
                new LanguageMapper.RawJudge0Language(43, "Plain Text"),
                new LanguageMapper.RawJudge0Language(44, "Executable")
        );

        LanguageMapper.MappedCatalog catalog = mapper.mapCatalog(raw);

        assertThat(catalog.orderedLanguages()).hasSize(11);
        assertThat(catalog.orderedLanguages())
                .extracting(LanguageResponse::key)
                .containsExactly("c", "cpp", "java", "python", "javascript", "csharp", "php", "go", "ruby", "typescript", "rust");

        LanguageResponse python = catalog.byId().get(71);
        assertThat(python).isNotNull();
        assertThat(python.name()).isEqualTo("Python (3.8.1)");
        assertThat(catalog.supportedIds()).doesNotContain(70, 79, 43, 44);
    }

    @Test
    void deduplicatesLanguageIdsUsingHashSet() {
        List<LanguageMapper.RawJudge0Language> raw = List.of(
                new LanguageMapper.RawJudge0Language(101, "Python (3.11.2)"),
                new LanguageMapper.RawJudge0Language(101, "Python (3.11.2 duplicate)"),
                new LanguageMapper.RawJudge0Language(102, "Go (1.20.1)")
        );

        LanguageMapper.MappedCatalog catalog = mapper.mapCatalog(raw);

        assertThat(catalog.orderedLanguages()).hasSize(2);
        assertThat(catalog.byId().get(101).name()).isEqualTo("Python (3.11.2)");
    }
}
