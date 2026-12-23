package com.fhirplatform.ai;

import java.util.List;

public record PatientContext(
        String promptText,
        List<SourceReference> sourceReferences
) {
    public record SourceReference(String resourceType, String resourceId, String date) {
        public SourceReference(String resourceType, String resourceId) {
            this(resourceType, resourceId, null);
        }
    }
}
