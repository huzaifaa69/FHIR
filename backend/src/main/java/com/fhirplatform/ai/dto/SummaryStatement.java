package com.fhirplatform.ai.dto;

import com.fhirplatform.ai.PatientContext.SourceReference;

import java.util.List;

public record SummaryStatement(
        String text,
        List<SourceReference> sources
) {}
