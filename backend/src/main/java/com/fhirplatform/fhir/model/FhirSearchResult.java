package com.fhirplatform.fhir.model;

import java.util.List;

/**
 * Wrapper for a list of resources returned from a FHIR query.
 */
public record FhirSearchResult<T>(
        List<T> resources,
        int total,
        String nextPageUrl
) {}
