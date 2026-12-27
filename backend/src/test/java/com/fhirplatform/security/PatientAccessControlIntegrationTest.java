package com.fhirplatform.security;

import com.fhirplatform.ai.LlmProvider;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PatientAccessControlIntegrationTest {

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

    @MockBean
    private LlmProvider llmProvider;

    private User adminUser;
    private User assignedStaff;
    private User unassignedStaff;
    private User assignedProvider;
    private User unassignedProvider;
    private User basicUser;
    private Patient patient1;
    private Patient patient2;

    @BeforeEach
    void setUp() {
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();

        Role adminRole = ensureRole("ADMIN");
        Role staffRole = ensureRole("STAFF");
        Role providerRole = ensureRole("PROVIDER");
        Role userRole = ensureRole("USER");

        adminUser = ensureUser("acl-admin@test.com", adminRole);
        assignedStaff = ensureUser("acl-assigned-staff@test.com", staffRole);
        unassignedStaff = ensureUser("acl-unassigned-staff@test.com", staffRole);
        assignedProvider = ensureUser("acl-assigned-provider@test.com", providerRole);
        unassignedProvider = ensureUser("acl-unassigned-provider@test.com", providerRole);
        basicUser = ensureUser("acl-basic-user@test.com", userRole);

        patient1 = patientRepository.save(new Patient("mock-patient-1", "John", "Smith", LocalDate.of(1970, 1, 1), "male"));
        patient2 = patientRepository.save(new Patient("mock-patient-2", "Jane", "Doe", LocalDate.of(1985, 5, 15), "female"));

        assignmentRepository.save(new UserPatientAssignment(assignedStaff, patient1));
        assignmentRepository.save(new UserPatientAssignment(assignedProvider, patient1));

        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generateText(anyString())).thenReturn("Grounded summary.");
    }

    @Test
    @WithMockUser(username = "acl-unassigned-staff@test.com", roles = "STAFF")
    void unassignedStaffGets403OnEveryPatientEndpointAndEmptyList() throws Exception {
        // Patient list returns only assigned patients (empty)
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        // Patient detail and FHIR endpoints return 403 without leaking patient info
        mockMvc.perform(get("/api/patients/" + patient1.getId()))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("John"))))
                .andExpect(content().string(not(containsString("Smith"))))
                .andExpect(content().string(not(containsString("mock-patient-1"))));

        mockMvc.perform(get("/api/patients/fhir/mock-patient-1"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("mock-patient-1"))));

        mockMvc.perform(post("/api/patients/fhir/mock-patient-1/sync").with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/patients/sync").with(csrf()))
                .andExpect(status().isForbidden());

        // Clinical endpoints return 403
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/encounters"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/observations"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/appointments"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/medications"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/conditions"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/allergies"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/clinical/sync").with(csrf()))
                .andExpect(status().isForbidden());

        // AI summary returns 403 without leaking patient info
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("mock-patient-1"))))
                .andExpect(content().string(not(containsString("John"))));
    }

    @Test
    @WithMockUser(username = "acl-assigned-staff@test.com", roles = "STAFF")
    void assignedStaffGets200ForAssignedPatientAnd403ForUnassignedPatient() throws Exception {
        // Patient list contains ONLY assigned patient1
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].fhirId").value("mock-patient-1"));

        // 200 on every endpoint for assigned patient1
        mockMvc.perform(get("/api/patients/" + patient1.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fhirId").value("mock-patient-1"));

        mockMvc.perform(get("/api/patients/fhir/mock-patient-1"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/patients/fhir/mock-patient-1/sync").with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/encounters"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/observations"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/appointments"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/medications"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/conditions"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/allergies"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        // 403 on unassigned patient2
        mockMvc.perform(get("/api/patients/" + patient2.getId()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/encounters"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/conditions"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/allergies"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/patients/" + patient2.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-admin@test.com", roles = "ADMIN")
    void adminGets200OnEveryEndpointForAllPatients() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));

        for (Patient p : new Patient[]{patient1, patient2}) {
            mockMvc.perform(get("/api/patients/" + p.getId()))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/fhir/" + p.getFhirId()))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/patients/fhir/" + p.getFhirId() + "/sync").with(csrf()))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/patients/" + p.getId() + "/clinical/sync").with(csrf()))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/encounters"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/observations"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/appointments"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/medications"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/conditions"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/patients/" + p.getId() + "/clinical/allergies"))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/patients/" + p.getId() + "/ai/summary")
                            .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @WithMockUser(username = "acl-basic-user@test.com", roles = "USER")
    void userRoleHasNoClinicalOrAiAccess() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/encounters"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/conditions"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/allergies"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-admin@test.com", roles = "ADMIN")
    void adminCanAssignAndUnassignPatients() throws Exception {
        mockMvc.perform(post("/api/admin/users/" + unassignedStaff.getId() + "/patients/" + patient1.getId()).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(unassignedStaff.getId().toString()))
                .andExpect(jsonPath("$.patientId").value(patient1.getId().toString()));

        mockMvc.perform(delete("/api/admin/users/" + unassignedStaff.getId() + "/patients/" + patient1.getId()).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = "acl-assigned-staff@test.com", roles = "STAFF")
    void nonAdminCannotAssignOrUnassignPatients() throws Exception {
        mockMvc.perform(post("/api/admin/users/" + unassignedStaff.getId() + "/patients/" + patient1.getId()).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/users/" + assignedStaff.getId() + "/patients/" + patient1.getId()).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-assigned-provider@test.com", roles = "PROVIDER")
    void assignedProviderCanAccessAssignedPatientAndNotUnassignedPatient() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].fhirId").value("mock-patient-1"));

        mockMvc.perform(get("/api/patients/" + patient1.getId()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/clinical/sync").with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/encounters"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/observations"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/appointments"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/medications"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/conditions"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/allergies"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        // Unassigned patient2 must still be 403, and bulk sync is ADMIN-only
        mockMvc.perform(get("/api/patients/" + patient2.getId()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/encounters"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/conditions"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient2.getId() + "/clinical/allergies"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/patients/sync").with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-unassigned-provider@test.com", roles = "PROVIDER")
    void unassignedProviderGets403AndEmptyList() throws Exception {
        mockMvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get("/api/patients/" + patient1.getId()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/observations"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/conditions"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/patients/" + patient1.getId() + "/clinical/allergies"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-admin@test.com", roles = "ADMIN")
    void adminCanChangeUserRole() throws Exception {
        mockMvc.perform(put("/api/admin/users/" + basicUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"PROVIDER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("PROVIDER"));

        mockMvc.perform(put("/api/admin/users/" + basicUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"SUPERUSER\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "acl-assigned-provider@test.com", roles = "PROVIDER")
    void nonAdminCannotChangeUserRole() throws Exception {
        mockMvc.perform(put("/api/admin/users/" + basicUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "acl-admin@test.com", roles = "ADMIN")
    void cannotDemoteLastRemainingAdmin() throws Exception {
        // Ensure adminUser is the only enabled ADMIN in this test transaction
        long adminCount = userRepository.countEnabledByRoleName("ADMIN");
        if (adminCount > 1) {
            userRepository.findAll().stream()
                    .filter(u -> !u.getId().equals(adminUser.getId()))
                    .filter(u -> u.getRoles().stream().anyMatch(r -> "ADMIN".equals(r.getName())))
                    .forEach(u -> {
                        u.replaceRole(ensureRole("USER"));
                        userRepository.save(u);
                    });
        }

        // Demoting the sole remaining ADMIN must fail with 400
        mockMvc.perform(put("/api/admin/users/" + adminUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"STAFF\"}"))
                .andExpect(status().isBadRequest());

        // Setting ADMIN -> ADMIN on the sole remaining admin is still allowed
        mockMvc.perform(put("/api/admin/users/" + adminUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk());

        // Promote a second ADMIN, then demoting the first succeeds, and demoting the second fails
        User secondAdmin = ensureUser("acl-second-admin@test.com", ensureRole("ADMIN"));
        mockMvc.perform(put("/api/admin/users/" + adminUser.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"PROVIDER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("PROVIDER"));

        mockMvc.perform(put("/api/admin/users/" + secondAdmin.getId() + "/role")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"STAFF\"}"))
                .andExpect(status().isBadRequest());
    }

    private Role ensureRole(String name) {
        return roleRepository.findByName(name)
                .orElseGet(() -> roleRepository.save(new Role(name, name)));
    }

    private User ensureUser(String email, Role role) {
        return userRepository.findByEmail(email)
                .orElseGet(() -> {
                    User u = new User(email, "hash", "Test", role.getName());
                    u.addRole(role);
                    return userRepository.save(u);
                });
    }
}
