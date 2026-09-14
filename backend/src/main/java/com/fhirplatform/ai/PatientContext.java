package com.fhirplatform.ai;

import java.util.List;

public record PatientContext(
        String promptText,
        List<SourceReference> sourceReferences
) {
    public record SourceReference(String resourceType, String resourceId) {}
}
