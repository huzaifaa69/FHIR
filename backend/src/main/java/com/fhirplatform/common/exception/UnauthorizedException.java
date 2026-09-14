package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Caller is not authenticated (401). */
public class UnauthorizedException extends ApplicationException {

    public UnauthorizedException(String message) {
        super(message, "UNAUTHORIZED", HttpStatus.UNAUTHORIZED);
    }

    public UnauthorizedException() {
        this("Authentication is required");
    }
}
