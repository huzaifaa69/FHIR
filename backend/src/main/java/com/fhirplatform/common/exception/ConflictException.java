package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Duplicate resource or state conflict (409). */
public class ConflictException extends ApplicationException {

    public ConflictException(String message) {
        super(message, "CONFLICT", HttpStatus.CONFLICT);
    }
}
