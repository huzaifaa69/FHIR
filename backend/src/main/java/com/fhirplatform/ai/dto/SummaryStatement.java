package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.PatientContext.SourceReference;

import java.util.List;

public record SummaryStatement(
        String text,
        List<SourceReference> sources,
        boolean verified
) {
    public SummaryStatement(String text, List<SourceReference> sources) {
        this(text, sources, sources != null && !sources.isEmpty());
    }
}
