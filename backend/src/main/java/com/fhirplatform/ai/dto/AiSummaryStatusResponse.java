package com.fhirplatform.ai.dto;

import java.time.Instant;

public record AiSummaryStatusResponse(
        String status,
        boolean cached,
        AiSummaryResponse summary,
        String error,
        Instant startedAt,
        Instant generatedAt
) {
    public static AiSummaryStatusResponse pending(Instant startedAt) {
        return new AiSummaryStatusResponse("pending", false, null, null, startedAt, null);
    }

    public static AiSummaryStatusResponse ready(AiSummaryResponse summary, boolean cached) {
        if (summary != null) {
            summary.setCached(cached);
        }
        return new AiSummaryStatusResponse(
                "ready",
                cached,
                summary,
                null,
                null,
                summary != null ? summary.getGeneratedAt() : null
        );
    }

    public static AiSummaryStatusResponse failed(String error) {
        return new AiSummaryStatusResponse("failed", false, null, error, null, null);
    }

    public static AiSummaryStatusResponse idle() {
        return new AiSummaryStatusResponse("idle", false, null, null, null, null);
    }
}
