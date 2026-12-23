package com.fhirplatform.fhir.config;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Configures the HAPI FHIR R4 client for a remote FHIR server (e.g., local HAPI FHIR or an external EHR).
 * In the {@code prod} profile, {@code fhir.remote.token} is strictly required.
 * In non-prod profiles ({@code dev}/{@code demo}), the bearer token is optional so the app can connect
 * to an unauthenticated local HAPI FHIR test server.
 */
@Configuration
@ConditionalOnProperty(name = "fhir.provider", havingValue = "remote")
public class RemoteFhirConfig {

    private static final Logger log = LoggerFactory.getLogger(RemoteFhirConfig.class);

    @Value("${fhir.remote.base-url:http://localhost:8090/fhir}")
    private String baseUrl;

    @Value("${fhir.remote.token:}")
    private String bearerToken;

    @Bean
    public IGenericClient remoteFhirClient(FhirContext fhirContext, Environment environment) {
        boolean isProd = environment.acceptsProfiles(Profiles.of("prod"));
        boolean hasToken = bearerToken != null && !bearerToken.isBlank();

        if (!hasToken && isProd) {
            throw new IllegalStateException("fhir.remote.token must be configured when fhir.provider=remote in prod profile");
        }

        fhirContext.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
        fhirContext.getRestfulClientFactory().setConnectTimeout(15_000);
        fhirContext.getRestfulClientFactory().setSocketTimeout(60_000);

        IGenericClient client = fhirContext.newRestfulGenericClient(baseUrl);
        if (hasToken) {
            client.registerInterceptor(new BearerTokenAuthInterceptor(bearerToken));
        } else {
            log.info("Connecting to remote FHIR server {} without bearer token (non-prod profile)", baseUrl);
        }

        return client;
    }
}
