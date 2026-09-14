package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Client sent an invalid request (400). */
public class BadRequestException extends ApplicationException {

    public BadRequestException(String message) {
        super(message, "BAD_REQUEST", HttpStatus.BAD_REQUEST);
    }
}
