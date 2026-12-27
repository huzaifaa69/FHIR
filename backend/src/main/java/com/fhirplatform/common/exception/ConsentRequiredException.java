package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when {@code pilot.require-consent=true} and a user attempts to open
 * patient details, clinical records, or AI summaries before patient consent is recorded.
 */
public class ConsentRequiredException extends ApplicationException {

    public ConsentRequiredException() {
        super(
                "Patient consent must be recorded before viewing clinical details or generating an AI summary.",
                "CONSENT_REQUIRED",
                HttpStatus.FORBIDDEN
        );
    }
}
