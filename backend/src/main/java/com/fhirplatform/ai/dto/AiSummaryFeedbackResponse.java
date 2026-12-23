package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.AiSummaryFeedback;

import java.time.Instant;
import java.util.UUID;

public record AiSummaryFeedbackResponse(
        UUID id,
        UUID auditLogId,
        UUID patientId,
        boolean accurate,
        Instant createdAt
) {
    public static AiSummaryFeedbackResponse fromEntity(AiSummaryFeedback feedback) {
        return new AiSummaryFeedbackResponse(
                feedback.getId(),
                feedback.getAuditLogId(),
                feedback.getPatient().getId(),
                feedback.isAccurate(),
                feedback.getCreatedAt()
        );
    }
}
