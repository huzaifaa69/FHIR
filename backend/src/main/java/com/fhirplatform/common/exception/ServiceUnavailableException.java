package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** An external service (FHIR provider, LLM, etc.) is unavailable (503). */
public class ServiceUnavailableException extends ApplicationException {

    public ServiceUnavailableException(String message) {
        super(message, "SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE);
    }

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, "SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, cause);
    }
}
