package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.SummaryStatement;

import java.util.List;

public record PatientContext(
        String promptText,
        List<SourceReference> sourceReferences,
        List<SummaryStatement> recordFacts
) {
    public PatientContext {
        sourceReferences = sourceReferences != null ? List.copyOf(sourceReferences) : List.of();
        recordFacts = recordFacts != null ? List.copyOf(recordFacts) : List.of();
    }

    public PatientContext(String promptText, List<SourceReference> sourceReferences) {
        this(promptText, sourceReferences, List.of());
    }

    public record SourceReference(String resourceType, String resourceId, String date) {
        public SourceReference(String resourceType, String resourceId) {
            this(resourceType, resourceId, null);
        }
    }
}
