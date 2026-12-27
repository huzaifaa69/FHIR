package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.PatientContext.SourceReference;

import java.util.List;

public record SummaryStatement(
        String text,
        List<SourceReference> sources,
        boolean verified,
        String origin
) {
    public static final String ORIGIN_RECORDS = "records";
    public static final String ORIGIN_AI = "ai";

    public SummaryStatement {
        sources = sources != null ? List.copyOf(sources) : List.of();
        if (origin == null || origin.isBlank()) {
            origin = ORIGIN_AI;
        }
    }

    public SummaryStatement(String text, List<SourceReference> sources, boolean verified) {
        this(text, sources, verified, ORIGIN_AI);
    }

    public SummaryStatement(String text, List<SourceReference> sources) {
        this(text, sources, sources != null && !sources.isEmpty(), ORIGIN_AI);
    }

    public static SummaryStatement fromRecords(String text, List<SourceReference> sources) {
        return new SummaryStatement(text, sources, true, ORIGIN_RECORDS);
    }

    public static SummaryStatement fromAi(String text, List<SourceReference> sources, boolean verified) {
        return new SummaryStatement(text, sources, verified, ORIGIN_AI);
    }
}
