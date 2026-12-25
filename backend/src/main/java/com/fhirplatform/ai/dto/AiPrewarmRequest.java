package com.fhirplatform.ai.dto;

import java.util.List;
import java.util.UUID;

public record AiPrewarmRequest(
        List<UUID> patientIds,
        boolean forceRegenerate
) {}
