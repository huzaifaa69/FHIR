package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Caller lacks the required role or permission (403). */
public class ForbiddenException extends ApplicationException {

    public ForbiddenException(String message) {
        super(message, "FORBIDDEN", HttpStatus.FORBIDDEN);
    }

    public ForbiddenException() {
        this("Access denied");
    }
}
