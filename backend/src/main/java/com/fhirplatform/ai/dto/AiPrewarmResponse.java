package com.fhirplatform.ai.dto;

import java.util.List;
import java.util.UUID;

public record AiPrewarmResponse(
        int queued,
        int alreadyCached,
        int notFound,
        int totalRequested,
        List<UUID> queuedPatientIds
) {}
