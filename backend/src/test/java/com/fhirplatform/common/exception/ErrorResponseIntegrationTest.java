package com.fhirplatform.common.exception;

import com.fhirplatform.common.dto.ApiErrorResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration test verifying that the exception handler + request ID filter
 * produce correct error responses through the full Spring MVC pipeline.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ErrorResponseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @org.springframework.security.test.context.support.WithMockUser
    void unknownEndpointReturns404WithRequestId() throws Exception {
        mockMvc.perform(get("/api/nonexistent"))
                .andExpect(status().isNotFound())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser
    void propagatesClientRequestId() throws Exception {
        mockMvc.perform(get("/api/nonexistent")
                        .header("X-Request-Id", "client-corr-id"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", "client-corr-id"))
                .andExpect(jsonPath("$.requestId").value("client-corr-id"));
    }

    @Test
    void healthEndpointReturns200() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
