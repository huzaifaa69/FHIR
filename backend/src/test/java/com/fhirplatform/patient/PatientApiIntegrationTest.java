package com.fhirplatform.patient;

import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.allergy.AllergyRepository;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.encounter.EncounterRepository;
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

import java.time.Instant;
import java.time.LocalDate;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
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
    private AllergyRepository allergyRepository;

    @Autowired
    private EncounterRepository encounterRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @BeforeEach
    void setup() {
        allergyRepository.deleteAllInBatch();
        encounterRepository.deleteAllInBatch();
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
        mockMvc.perform(post("/api/patients/fhir/" + fhirId + "/sync").with(csrf()))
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
        mockMvc.perform(post("/api/patients/sync").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.synced").isNumber());
    }

    @Test
    @WithMockUser(username = "staff@test.com", roles = "STAFF")
    void bulkSyncForbiddenForStaff() throws Exception {
        mockMvc.perform(post("/api/patients/sync").with(csrf()))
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

    @Test
    @WithMockUser(username = "admin@test.com", roles = "ADMIN")
    void patientListReturnsAllergyCountsLastVisitDateSearchAndDefaultSort() throws Exception {
        Patient pZ = patientRepository.save(new Patient("opd-z", "Zara", "Verma", LocalDate.of(1980, 3, 10), "female"));
        Patient pA = patientRepository.save(new Patient("opd-a", "Aarav", "Bhat", LocalDate.of(1972, 6, 15), "male"));

        allergyRepository.save(new Allergy("alg-high", pA, "7980", "Penicillin", "active", "high", "Hives", Instant.parse("2025-02-01T10:00:00Z")));
        allergyRepository.save(new Allergy("alg-low", pA, "1234", "Dust", "active", "low", "Sneezing", Instant.parse("2025-03-01T10:00:00Z")));

        Instant earlier = Instant.parse("2026-01-10T09:00:00Z");
        Instant latest = Instant.parse("2026-10-15T11:30:00Z");
        encounterRepository.save(new Encounter("enc-1", pA, "finished", "AMB", earlier, earlier.plusSeconds(1200)));
        encounterRepository.save(new Encounter("enc-2", pA, "finished", "AMB", latest, latest.plusSeconds(1200)));

        // Default alphabetical sort puts Bhat before Verma, with computed allergy counts and latest visit
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].fhirId").value("opd-a"))
                .andExpect(jsonPath("$.content[0].allergyCount").value(2))
                .andExpect(jsonPath("$.content[0].highCriticalityAllergyCount").value(1))
                .andExpect(jsonPath("$.content[0].lastVisitDate").value("2026-10-15T11:30:00Z"))
                .andExpect(jsonPath("$.content[1].fhirId").value("opd-z"))
                .andExpect(jsonPath("$.content[1].allergyCount").value(0))
                .andExpect(jsonPath("$.content[1].highCriticalityAllergyCount").value(0));

        // Search by name filters accurately
        mockMvc.perform(get("/api/patients").param("search", "verma"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].fhirId").value("opd-z"));

        // Invalid sort parameter falls back safely instead of 500
        mockMvc.perform(get("/api/patients").param("sort", "nonExistentField,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fhirId").value("opd-a"));
    }

    @Test
    @WithMockUser(username = "staff@test.com", roles = "STAFF")
    void patientSearchRespectsPatientLevelAssignments() throws Exception {
        Patient assigned = patientRepository.save(new Patient("opd-assigned", "Kiran", "Rao", LocalDate.of(1984, 5, 1), "male"));
        patientRepository.save(new Patient("opd-hidden", "Kiran", "Rao-Unassigned", LocalDate.of(1985, 5, 1), "female"));
        User staff = userRepository.findByEmail("staff@test.com").orElseThrow();
        assignmentRepository.save(new UserPatientAssignment(staff, assigned));

        mockMvc.perform(get("/api/patients").param("search", "Kiran"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].fhirId").value("opd-assigned"));
    }

    @Test
    @WithMockUser(username = "admin@test.com", roles = "ADMIN")
    void adminCanListUsers() throws Exception {
        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(2)));
    }

    @Test
    @WithMockUser(username = "staff@test.com", roles = "STAFF")
    void nonAdminCannotListUsers() throws Exception {
        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isForbidden());
    }
}
