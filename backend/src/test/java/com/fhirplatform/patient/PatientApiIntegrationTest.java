package com.fhirplatform.patient;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PatientApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PatientRepository patientRepository;

    @BeforeEach
    void setup() {
        patientRepository.deleteAllInBatch();
    }

    @Test
    @WithMockUser(roles = "STAFF")
    void syncAndGetPatientFlow() throws Exception {
        // 1. Sync mock patient 1
        String fhirId = "mock-patient-1";
        mockMvc.perform(post("/api/patients/fhir/" + fhirId + "/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fhirId").value(fhirId))
                .andExpect(jsonPath("$.firstName").value("John"))
                .andExpect(jsonPath("$.id").isNotEmpty());

        // 2. List patients
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fhirId").value(fhirId));

        // 3. Get specific patient by fhir id
        mockMvc.perform(get("/api/patients/fhir/" + fhirId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("John"));
    }

    @Test
    @WithMockUser(roles = "STAFF")
    void bulkSyncMasterPatientIndex() throws Exception {
        // Since mock provider has a few mock patients, this should sync them
        mockMvc.perform(post("/api/patients/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.synced").isNumber());
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "USER")
    void forbiddenRoleReturns403() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isForbidden());
    }
}
