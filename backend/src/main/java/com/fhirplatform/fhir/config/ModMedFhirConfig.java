package com.fhirplatform.fhir.config;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "fhir.provider", havingValue = "modmed")
public class ModMedFhirConfig {

    @Value("${fhir.modmed.base-url:https://api.modmed.com/fhir/r4}")
    private String baseUrl;

    @Value("${fhir.modmed.token:mock-token}")
    private String bearerToken;

    @Bean
    public IGenericClient modMedFhirClient(FhirContext fhirContext) {
        // Disable server validation for the demo
        fhirContext.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
        
        IGenericClient client = fhirContext.newRestfulGenericClient(baseUrl);
        
        // Add bearer token auth
        if (bearerToken != null && !bearerToken.isBlank()) {
            client.registerInterceptor(new BearerTokenAuthInterceptor(bearerToken));
        }
        
        return client;
    }
}
