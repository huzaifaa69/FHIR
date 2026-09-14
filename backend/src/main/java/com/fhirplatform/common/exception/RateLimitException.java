package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Rate limit exceeded (429). */
public class RateLimitException extends ApplicationException {

    public RateLimitException(String message) {
        super(message, "RATE_LIMIT_EXCEEDED", HttpStatus.TOO_MANY_REQUESTS);
    }

    public RateLimitException() {
        this("Rate limit exceeded. Please try again later.");
    }
}
