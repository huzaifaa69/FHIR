package com.fhirplatform.fhir.validation;

import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ValidationResult;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class FhirResourceValidator {

    private static final Logger log = LoggerFactory.getLogger(FhirResourceValidator.class);
    private final FhirValidator validator;

    public FhirResourceValidator(FhirValidator validator) {
        this.validator = validator;
    }

    /**
     * Validates a FHIR resource.
     * @param resource the HAPI FHIR resource
     * @return true if valid (or has only warnings/info), false if errors exist
     */
    public boolean isValid(IBaseResource resource) {
        ValidationResult result = validator.validateWithResult(resource);
        
        if (!result.isSuccessful()) {
            log.warn("FHIR Validation failed for resource {}: {}", 
                    resource.getIdElement().getIdPart(), 
                    result.getMessages());
        }
        
        return result.isSuccessful();
    }
}
