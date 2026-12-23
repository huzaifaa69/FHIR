package com.fhirplatform.patient;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PatientApiIntegrationTest {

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

    @BeforeEach
    void setup() {
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();

        Role adminRole = roleRepository.findByName("ADMIN")
                .orElseGet(() -> roleRepository.save(new Role("ADMIN", "Admin")));
        Role staffRole = roleRepository.findByName("STAFF")
                .orElseGet(() -> roleRepository.save(new Role("STAFF", "Staff")));

        if (userRepository.findByEmail("admin@test.com").isEmpty()) {
            User admin = new User("admin@test.com", "hash", "Admin", "User");
            admin.addRole(adminRole);
            userRepository.save(admin);
        }
        if (userRepository.findByEmail("staff@test.com").isEmpty()) {
            User staff = new User("staff@test.com", "hash", "Staff", "User");
            staff.addRole(staffRole);
            userRepository.save(staff);
        }
    }

    @Test
    @WithMockUser(username = "admin@test.com", roles = "ADMIN")
    void syncAndGetPatientFlow() throws Exception {
        String fhirId = "mock-patient-1";
        mockMvc.perform(post("/api/patients/fhir/" + fhirId + "/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fhirId").value(fhirId))
                .andExpect(jsonPath("$.firstName").value("John"))
                .andExpect(jsonPath("$.id").isNotEmpty());

        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fhirId").value(fhirId));

        mockMvc.perform(get("/api/patients/fhir/" + fhirId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("John"));
    }

    @Test
    @WithMockUser(username = "admin@test.com", roles = "ADMIN")
    void bulkSyncMasterPatientIndex() throws Exception {
        mockMvc.perform(post("/api/patients/sync"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.synced").isNumber());
    }

    @Test
    @WithMockUser(username = "staff@test.com", roles = "STAFF")
    void bulkSyncForbiddenForStaff() throws Exception {
        mockMvc.perform(post("/api/patients/sync"))
                .andExpect(status().isForbidden());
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
