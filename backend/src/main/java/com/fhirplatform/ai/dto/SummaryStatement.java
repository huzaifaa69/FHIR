package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.PatientContext.SourceReference;

import java.util.List;

public record SummaryStatement(
        String text,
        List<SourceReference> sources,
        boolean verified,
        String origin,
        String note
) {
    public static final String ORIGIN_RECORDS = "records";
    public static final String ORIGIN_AI = "ai";

    public SummaryStatement {
        sources = sources != null ? List.copyOf(sources) : List.of();
        if (origin == null || origin.isBlank()) {
            origin = ORIGIN_AI;
        }
        if (note != null && note.isBlank()) {
            note = null;
        }
    }

    public SummaryStatement(String text, List<SourceReference> sources, boolean verified, String origin) {
        this(text, sources, verified, origin, null);
    }

    public SummaryStatement(String text, List<SourceReference> sources, boolean verified) {
        this(text, sources, verified, ORIGIN_AI, null);
    }

    public SummaryStatement(String text, List<SourceReference> sources) {
        this(text, sources, sources != null && !sources.isEmpty(), ORIGIN_AI, null);
    }

    public static SummaryStatement fromRecords(String text, List<SourceReference> sources) {
        return new SummaryStatement(text, sources, true, ORIGIN_RECORDS, null);
    }

    public static SummaryStatement fromAi(String text, List<SourceReference> sources, boolean verified) {
        return new SummaryStatement(text, sources, verified, ORIGIN_AI, null);
    }

    public static SummaryStatement fromAi(String text, List<SourceReference> sources, boolean verified, String note) {
        return new SummaryStatement(text, sources, verified, ORIGIN_AI, note);
    }
}
