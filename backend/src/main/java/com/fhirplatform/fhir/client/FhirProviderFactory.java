package com.fhirplatform.fhir.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Selects the appropriate FHIR provider based on application configuration.
 */
@Component
public class FhirProviderFactory {

    private static final Logger log = LoggerFactory.getLogger(FhirProviderFactory.class);
    
    private final Map<String, FhirProviderClient> clients;
    private final String defaultProviderName;

    public FhirProviderFactory(
            List<FhirProviderClient> clientList,
            @Value("${fhir.provider:mock}") String defaultProviderName) {
        
        this.clients = clientList.stream()
                .collect(Collectors.toMap(
                        c -> c.getProviderName().toLowerCase(),
                        c -> c
                ));
        this.defaultProviderName = defaultProviderName.toLowerCase();
        
        log.info("Initialized FhirProviderFactory with default provider '{}'. Available providers: {}", 
                this.defaultProviderName, this.clients.keySet());
    }

    /**
     * Gets the default provider as configured in application properties.
     */
    public FhirProviderClient getDefaultClient() {
        return getClient(defaultProviderName);
    }

    /**
     * Gets a specific provider by name.
     */
    public FhirProviderClient getClient(String providerName) {
        String key = providerName != null ? providerName.toLowerCase() : defaultProviderName;
        FhirProviderClient client = clients.get(key);
        
        if (client == null) {
            throw new IllegalArgumentException("No FHIR provider registered with name: " + key);
        }
        
        return client;
    }
}
