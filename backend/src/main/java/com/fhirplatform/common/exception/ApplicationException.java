package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Base exception for all application-specific errors.
 *
 * <p>Each subclass specifies an HTTP status and a machine-readable error code
 * that the {@link GlobalExceptionHandler} translates into a consistent API response.</p>
 */
public abstract class ApplicationException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    protected ApplicationException(String message, String code, HttpStatus status) {
        super(message);
        this.code = code;
        this.status = status;
    }

    protected ApplicationException(String message, String code, HttpStatus status, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
