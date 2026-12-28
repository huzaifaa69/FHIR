package com.fhirplatform.clinical;

import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ClinicalApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    private UUID patientId;
    private User staffUser;

    @BeforeEach
    void setup() {
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();

        Role staffRole = roleRepository.findByName("STAFF")
                .orElseGet(() -> roleRepository.save(new Role("STAFF", "Staff")));

        staffUser = userRepository.findByEmail("clinical-staff@test.com")
                .orElseGet(() -> {
                    User u = new User("clinical-staff@test.com", "hash", "Clinical", "Staff");
                    u.addRole(staffRole);
                    return userRepository.save(u);
                });

        Patient p = patientRepository.save(new Patient("mock-patient-1", "John", "Smith", LocalDate.of(1970, 1, 1), "male"));
        patientId = p.getId();
        assignmentRepository.save(new UserPatientAssignment(staffUser, p));
    }

    @Test
    @WithMockUser(username = "clinical-staff@test.com", roles = "STAFF")
    void syncAndGetClinicalDataFlow() throws Exception {
        mockMvc.perform(post("/api/patients/" + patientId + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-1"))
                .andExpect(jsonPath("$[0].status").value("finished"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/observations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-obs-1"))
                .andExpect(jsonPath("$[0].value").value("120"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/appointments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-appt-1"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/medications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fhirId").value("mock-med-1"))
                .andExpect(jsonPath("$[0].dosageInstruction").value("Take 1 capsule by mouth 3 times a day for 7 days"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/conditions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-condition-1"))
                .andExpect(jsonPath("$[0].display").value("Essential hypertension"))
                .andExpect(jsonPath("$[0].clinicalStatus").value("active"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/allergies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-allergy-1"))
                .andExpect(jsonPath("$[0].substanceDisplay").value("Penicillin"))
                .andExpect(jsonPath("$[0].criticality").value("high"))
                .andExpect(jsonPath("$[0].reactionText").value("Hives (urticaria) (severe)"));
    }

    @Test
    @WithMockUser(username = "clinical-staff@test.com", roles = "STAFF")
    void syncAndGetClinicalDataFlow_Patient2() throws Exception {
        Patient p2 = patientRepository.save(new Patient("mock-patient-2", "Jane", "Doe", LocalDate.of(1980, 2, 2), "female"));
        UUID patientId2 = p2.getId();
        assignmentRepository.save(new UserPatientAssignment(staffUser, p2));

        mockMvc.perform(post("/api/patients/" + patientId2 + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-2"));

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/observations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-obs-2"))
                .andExpect(jsonPath("$[0].value").value("4.2"));

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/appointments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-appt-2"));

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/medications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-med-2"));

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/conditions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-condition-2"))
                .andExpect(jsonPath("$[0].display").value("Type 2 diabetes mellitus"));

        mockMvc.perform(get("/api/patients/" + patientId2 + "/clinical/allergies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post("/api/patients/" + patientId + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/encounters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-encounter-1"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/conditions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-condition-1"));

        mockMvc.perform(get("/api/patients/" + patientId + "/clinical/allergies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fhirId").value("mock-allergy-1"));
    }

    @Test
    @WithMockUser(username = "clinical-staff@test.com", roles = "STAFF")
    void getAllergiesSortsHighCriticalityFirstThenNewestRecordedDate() throws Exception {
        Patient opd8 = patientRepository.save(new Patient("opd-patient-8", "Padmavathi", "Kommireddy", LocalDate.of(1954, 1, 10), "female"));
        assignmentRepository.save(new UserPatientAssignment(staffUser, opd8));

        mockMvc.perform(post("/api/patients/" + opd8.getId() + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/patients/" + opd8.getId() + "/clinical/allergies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].fhirId").value("opd8-alg-1"))
                .andExpect(jsonPath("$[0].substanceDisplay").value("Penicillin"))
                .andExpect(jsonPath("$[0].criticality").value("high"))
                .andExpect(jsonPath("$[1].fhirId").value("opd8-alg-3"))
                .andExpect(jsonPath("$[1].substanceDisplay").value("Diclofenac"))
                .andExpect(jsonPath("$[2].fhirId").value("opd8-alg-2"))
                .andExpect(jsonPath("$[2].substanceDisplay").value("Sulfamethoxazole"));
    }
}
