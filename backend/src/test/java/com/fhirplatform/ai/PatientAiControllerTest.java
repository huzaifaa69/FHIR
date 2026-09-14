package com.fhirplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import com.fhirplatform.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class PatientAiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PatientAiService patientAiService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private LlmProvider llmProvider;

    @MockBean
    private AiAuditService aiAuditService;

    @Test
    void testAiEndpointRequiresAuthentication() throws Exception {
        UUID patientId = UUID.randomUUID();
        mockMvc.perform(post("/api/patients/{id}/ai/summary", patientId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AiSummaryRequest())))
                .andExpect(status().isUnauthorized()); // 401
    }

    @Test
    @WithMockUser(username = "doctor@demo.com", roles = {"PROVIDER"})
    void testAiEndpointHandles503() throws Exception {
        UUID patientId = UUID.randomUUID();
        when(llmProvider.isAvailable()).thenReturn(true);
        when(patientAiService.generatePatientSummary(eq(patientId), eq("doctor@demo.com"), any()))
                .thenThrow(new LlmProviderException("Service Unavailable"));

        mockMvc.perform(post("/api/patients/{id}/ai/summary", patientId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AiSummaryRequest())))
                .andExpect(status().isServiceUnavailable()) // 503
                .andExpect(jsonPath("$.message").value("AI service encountered an error: Service Unavailable"));
    }

    @Test
    @WithMockUser(username = "doctor@demo.com", roles = {"PROVIDER"})
    void testAiEndpointSuccess() throws Exception {
        UUID patientId = UUID.randomUUID();
        AiSummaryResponse mockResponse = new AiSummaryResponse(patientId, "Generated Summary", java.util.Collections.emptyList(), "test", true, java.time.Instant.now());
        when(llmProvider.isAvailable()).thenReturn(true);
        when(patientAiService.generatePatientSummary(eq(patientId), eq("doctor@demo.com"), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(post("/api/patients/{id}/ai/summary", patientId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AiSummaryRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Generated Summary"));
    }
}
