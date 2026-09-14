package com.fhirplatform.common.util;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link RequestIdFilter}.
 */
class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @AfterEach
    void cleanMdc() {
        MDC.clear();
    }

    @Test
    void generatesRequestIdWhenHeaderAbsent() throws ServletException, IOException {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, (req, res) -> {
            // Inside the filter chain, MDC should have the request ID
            String mdcId = MDC.get(RequestIdFilter.MDC_REQUEST_ID);
            assertThat(mdcId).isNotBlank();
        });

        String responseId = response.getHeader(RequestIdFilter.REQUEST_ID_HEADER);
        assertThat(responseId).isNotBlank();
        // MDC is cleared after the filter completes
        assertThat(MDC.get(RequestIdFilter.MDC_REQUEST_ID)).isNull();
    }

    @Test
    void propagatesIncomingRequestId() throws ServletException, IOException {
        var request = new MockHttpServletRequest();
        request.addHeader(RequestIdFilter.REQUEST_ID_HEADER, "incoming-id-123");
        var response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, (req, res) -> {
            assertThat(MDC.get(RequestIdFilter.MDC_REQUEST_ID)).isEqualTo("incoming-id-123");
        });

        assertThat(response.getHeader(RequestIdFilter.REQUEST_ID_HEADER))
                .isEqualTo("incoming-id-123");
    }

    @Test
    void clearsMdcEvenOnException() throws ServletException, IOException {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();

        FilterChain failingChain = (req, res) -> {
            throw new RuntimeException("simulated failure");
        };

        try {
            filter.doFilterInternal(request, response, failingChain);
        } catch (RuntimeException ignored) {
            // expected
        }

        // MDC must be cleaned up even after an exception
        assertThat(MDC.get(RequestIdFilter.MDC_REQUEST_ID)).isNull();
    }
}
