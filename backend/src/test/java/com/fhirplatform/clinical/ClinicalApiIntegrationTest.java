package com.fhirplatform.clinical;

import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ClinicalApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PatientRepository patientRepository;

    private UUID patientId;

    @BeforeEach
    void setup() {
        patientRepository.deleteAllInBatch();
        Patient p = new Patient("mock-patient-1", "John", "Smith", LocalDate.of(1970, 1, 1), "male");
        patientId = patientRepository.save(p).getId();
    }

    @Test
    @WithMockUser(roles = "STAFF")
    void syncAndGetClinicalDataFlow() throws Exception {
        // 1. Sync clinical data
        mockMvc.perform(post("/api/patients/" + patientId + "/clinical/sync"))
                .andExpect(status().isOk());

        // 2. Verify Encounters
        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-1"))
                .andExpect(jsonPath("$[0].status").value("finished"));

        // 3. Verify Observations
        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/observations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-obs-1"))
                .andExpect(jsonPath("$[0].value").value("120"));

        // 4. Verify Appointments
        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/appointments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-appt-1"));

        // 5. Verify Medications
        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/medications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-med-1"));
    }

    @Test
    @WithMockUser(roles = "STAFF")
    void syncAndGetClinicalDataFlow_Patient2() throws Exception {
        Patient p2 = new Patient("mock-patient-2", "Jane", "Doe", LocalDate.of(1980, 2, 2), "female");
        UUID patientId2 = patientRepository.save(p2).getId();

        // 1. Sync clinical data for patient 2
        mockMvc.perform(post("/api/patients/" + patientId2 + "/clinical/sync"))
                .andExpect(status().isOk());

        // 2. Verify Encounters (should only see mock-encounter-2)
        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-2"));

        // 3. Verify Observations (should only see mock-obs-2)
        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/observations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-obs-2"))
                .andExpect(jsonPath("$[0].value").value("4.2"));

        // 4. Verify Appointments
        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/appointments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-appt-2"));

        // 5. Verify Medications
        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/medications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-med-2"));
                
        // Ensure Patient 1 still has independent data
        mockMvc.perform(post("/api/patients/" + patientId + "/clinical/sync"))
                .andExpect(status().isOk());
                
        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-1"));
    }
}
