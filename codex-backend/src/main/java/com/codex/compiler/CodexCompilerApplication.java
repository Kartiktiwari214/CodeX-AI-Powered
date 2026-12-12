package com.codex.compiler;

import com.codex.compiler.config.CompilerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Entry point for CodeX With kartik online compiler platform.
 */
@SpringBootApplication
@EnableConfigurationProperties(CompilerProperties.class)
public class CodexCompilerApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodexCompilerApplication.class, args);
    }
}
