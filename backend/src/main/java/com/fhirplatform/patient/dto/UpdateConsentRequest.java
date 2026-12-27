package com.fhirplatform.patient.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record UpdateConsentRequest(
        @NotNull(message = "consentRecorded is required")
        Boolean consentRecorded,
        Instant consentDate,
        @Size(max = 2000, message = "Note must be at most 2000 characters")
        String note
) {}
