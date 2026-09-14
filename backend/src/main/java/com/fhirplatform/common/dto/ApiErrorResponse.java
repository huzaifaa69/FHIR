package com.fhirplatform.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Standardized API error response.
 *
 * <p>Every error returned by the platform uses this format so clients
 * can parse and display errors consistently.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String requestId,
        List<String> details
) {

    public ApiErrorResponse(int status, String code, String message, String requestId) {
        this(Instant.now(), status, code, message, requestId, null);
    }

    public ApiErrorResponse(int status, String code, String message, String requestId,
                            List<String> details) {
        this(Instant.now(), status, code, message, requestId, details);
    }
}
