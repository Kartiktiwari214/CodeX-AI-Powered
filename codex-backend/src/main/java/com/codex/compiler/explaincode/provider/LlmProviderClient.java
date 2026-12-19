package com.codex.compiler.explaincode.provider;

import com.codex.compiler.explaincode.prompt.PromptTemplateBuilder;

/**
 * Provider-agnostic LLM client interface for Explain Code.
 */
public interface LlmProviderClient {

    record LlmRawResult(String jsonContent, String modelName, Integer tokensUsed) {
    }

    String providerName();

    LlmRawResult generateExplanation(PromptTemplateBuilder.BuiltExplainPrompt prompt);
}
