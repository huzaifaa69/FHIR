package com.fhirplatform.ai.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AiSummaryFeedbackRequest(
        UUID auditLogId,
        @NotNull(message = "Accuracy rating is required")
        Boolean accurate
) {}
