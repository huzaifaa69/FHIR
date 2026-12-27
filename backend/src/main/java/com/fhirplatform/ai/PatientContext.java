package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.SummaryStatement;

import java.util.List;

public record PatientContext(
        String promptText,
        List<SourceReference> sourceReferences,
        List<SummaryStatement> recordFacts,
        OverviewMetadata overviewMetadata
) {
    public PatientContext {
        sourceReferences = sourceReferences != null ? List.copyOf(sourceReferences) : List.of();
        recordFacts = recordFacts != null ? List.copyOf(recordFacts) : List.of();
    }

    public PatientContext(String promptText, List<SourceReference> sourceReferences) {
        this(promptText, sourceReferences, List.of(), null);
    }

    public PatientContext(String promptText, List<SourceReference> sourceReferences, List<SummaryStatement> recordFacts) {
        this(promptText, sourceReferences, recordFacts, null);
    }

    public boolean isOverviewMode() {
        return overviewMetadata != null;
    }

    public record SourceReference(String resourceType, String resourceId, String date) {
        public SourceReference(String resourceType, String resourceId) {
            this(resourceType, resourceId, null);
        }
    }

    public record ActiveConditionInfo(String name, SourceReference sourceReference) {}

    public record OverviewMetadata(
            SourceReference patientSource,
            String firstName,
            String lastName,
            Integer ageYears,
            List<ActiveConditionInfo> activeConditions
    ) {
        public OverviewMetadata {
            activeConditions = activeConditions != null ? List.copyOf(activeConditions) : List.of();
        }
    }
}
