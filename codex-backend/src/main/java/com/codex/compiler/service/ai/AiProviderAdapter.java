package com.codex.compiler.service.ai;

import com.codex.compiler.config.CompilerProperties;
import com.codex.compiler.service.PromptBuilderService;
import org.springframework.web.client.RestClient;

/**
 * Provider-agnostic adapter interface for calling external LLM APIs (e.g., Gemini, OpenAI).
 */
public interface AiProviderAdapter {

    String providerKey();

    String defaultModel();

    String generateStructuredJson(
            RestClient restClient,
            CompilerProperties.Ai aiConfig,
            String resolvedApiKey,
            PromptBuilderService.BuiltPrompt prompt
    );
}
