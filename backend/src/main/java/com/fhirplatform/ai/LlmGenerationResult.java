package com.fhirplatform.ai;

/**
 * Metadata-only result from an LLM text generation call.
 */
public record LlmGenerationResult(
        String text,
        Integer promptEvalCount,
        Integer evalCount,
        Long durationMs,
        Integer numCtx
) {}
