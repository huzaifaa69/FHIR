package com.fhirplatform.common.exception;

import com.fhirplatform.common.dto.ApiErrorResponse;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link GlobalExceptionHandler}.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleResourceNotFound() {
        MDC.put("requestId", "test-req-1");
        var ex = new ResourceNotFoundException("Patient", "123");

        ResponseEntity<ApiErrorResponse> response = handler.handleApplicationException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(404);
        assertThat(body.code()).isEqualTo("RESOURCE_NOT_FOUND");
        assertThat(body.message()).contains("Patient", "123");
        assertThat(body.requestId()).isEqualTo("test-req-1");

        MDC.clear();
    }

    @Test
    void handleBadRequest() {
        var ex = new BadRequestException("Invalid search parameter");

        ResponseEntity<ApiErrorResponse> response = handler.handleApplicationException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void handleRateLimit() {
        var ex = new RateLimitException();

        ResponseEntity<ApiErrorResponse> response = handler.handleApplicationException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getBody().code()).isEqualTo("RATE_LIMIT_EXCEEDED");
    }

    @Test
    void handleUnexpectedException() {
        var ex = new RuntimeException("something broke");

        ResponseEntity<ApiErrorResponse> response = handler.handleUnexpected(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.code()).isEqualTo("INTERNAL_ERROR");
        // Must not leak internal exception message
        assertThat(body.message()).doesNotContain("something broke");
    }
}
