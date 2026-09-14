package com.fhirplatform.fhir.model;

public record FhirConnectionConfig(
        String providerName,
        String baseUrl,
        String authUrl,
        String tokenUrl,
        String clientId,
        String clientSecret,
        String patientId
) {}
