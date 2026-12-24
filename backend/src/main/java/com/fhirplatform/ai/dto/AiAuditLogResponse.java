package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.AiAuditLog;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata-only view of an AI audit log entry (never exposes prompts or PHI).
 */
public record AiAuditLogResponse(
        UUID id,
        UUID patientId,
        String model,
        boolean success,
        Integer promptEvalCount,
        Integer evalCount,
        Long durationMs,
        Integer numCtx,
        Boolean promptTruncated,
        Instant createdAt
) {
    public static AiAuditLogResponse fromEntity(AiAuditLog entity) {
        return new AiAuditLogResponse(
                entity.getId(),
                entity.getPatientId(),
                entity.getModel(),
                entity.isSuccess(),
                entity.getPromptEvalCount(),
                entity.getEvalCount(),
                entity.getDurationMs(),
                entity.getNumCtx(),
                entity.getPromptTruncated(),
                entity.getCreatedAt()
        );
    }
}
