package com.fhirplatform.common.exception;

import org.springframework.http.HttpStatus;

/** Requested resource does not exist (404). */
public class ResourceNotFoundException extends ApplicationException {

    public ResourceNotFoundException(String resourceType, String resourceId) {
        super(
                String.format("%s not found: %s", resourceType, resourceId),
                "RESOURCE_NOT_FOUND",
                HttpStatus.NOT_FOUND
        );
    }

    public ResourceNotFoundException(String message) {
        super(message, "RESOURCE_NOT_FOUND", HttpStatus.NOT_FOUND);
    }
}
