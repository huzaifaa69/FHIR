package com.fhirplatform.ai;

public interface LlmProvider {

    /**
     * Generates a response from the underlying LLM provider based on a specific prompt.
     *
     * @param prompt The complete, secure prompt string.
     * @return The generated text response.
     * @throws LlmProviderException if the provider is unavailable or fails.
     */
    String generateText(String prompt);

    /**
     * Generates a response along with token/latency metadata when supported by the provider.
     */
    default LlmGenerationResult generate(String prompt) {
        return new LlmGenerationResult(generateText(prompt), null, null, null, null);
    }

    /**
     * Checks if the LLM provider is currently accessible.
     *
     * @return true if available, false otherwise.
     */
    boolean isAvailable();
}
