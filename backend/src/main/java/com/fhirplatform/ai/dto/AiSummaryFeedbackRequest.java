package com.fhirplatform.ai.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AiSummaryFeedbackRequest(
        @NotNull(message = "Audit log ID is required")
        UUID auditLogId,
        @NotNull(message = "Accuracy rating is required")
        Boolean accurate
) {}
