package com.fhirplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.*;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AiSummaryFeedbackIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @Autowired
    private AiAuditLogRepository auditLogRepository;

    @Autowired
    private AiSummaryFeedbackRepository feedbackRepository;

    @MockBean
    private LlmProvider llmProvider;

    private Patient patient1;
    private Patient patient2;

    @BeforeEach
    void setUp() {
        feedbackRepository.deleteAllInBatch();
        auditLogRepository.deleteAllInBatch();
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();

        Role providerRole = roleRepository.findByName("PROVIDER")
                .orElseGet(() -> roleRepository.save(new Role("PROVIDER", "Provider")));
        Role staffRole = roleRepository.findByName("STAFF")
                .orElseGet(() -> roleRepository.save(new Role("STAFF", "Staff")));

        User provider = userRepository.findByEmail("ai-provider@test.com").orElseGet(() -> {
            User u = new User("ai-provider@test.com", "hash", "Dr", "Provider");
            u.addRole(providerRole);
            return userRepository.save(u);
        });
        userRepository.findByEmail("ai-unassigned@test.com").orElseGet(() -> {
            User u = new User("ai-unassigned@test.com", "hash", "Unassigned", "Staff");
            u.addRole(staffRole);
            return userRepository.save(u);
        });

        patient1 = patientRepository.save(new Patient("mock-patient-1", "John", "Smith", LocalDate.of(1970, 1, 1), "male"));
        patient2 = patientRepository.save(new Patient("mock-patient-2", "Jane", "Doe", LocalDate.of(1985, 5, 15), "female"));
        assignmentRepository.save(new UserPatientAssignment(provider, patient1));

        when(llmProvider.isAvailable()).thenReturn(true);
        int age1 = java.time.Period.between(LocalDate.of(1970, 1, 1), LocalDate.now(java.time.ZoneOffset.UTC)).getYears();
        when(llmProvider.generateText(anyString()))
                .thenReturn("- A " + age1 + "-year-old male with no active conditions recorded.");
    }

    @Test
    @WithMockUser(username = "ai-provider@test.com", roles = "PROVIDER")
    void generatesCitedStatementsLogsNoPhiAndSavesClinicianFeedback() throws Exception {
        int age1 = java.time.Period.between(LocalDate.of(1970, 1, 1), LocalDate.now(java.time.ZoneOffset.UTC)).getYears();
        String expectedOverview = "A " + age1 + "-year-old male with no active conditions recorded.";
        String body = mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditLogId").isNotEmpty())
                .andExpect(jsonPath("$.disclaimer").value("AI-generated summary. Verify against the source records."))
                .andExpect(jsonPath("$.statements.length()").value(5))
                .andExpect(jsonPath("$.statements[0].origin").value("records"))
                .andExpect(jsonPath("$.statements[0].text").value("No allergy information recorded"))
                .andExpect(jsonPath("$.statements[0].verified").value(true))
                .andExpect(jsonPath("$.statements[1].origin").value("records"))
                .andExpect(jsonPath("$.statements[1].text").value("No active conditions recorded"))
                .andExpect(jsonPath("$.statements[2].origin").value("records"))
                .andExpect(jsonPath("$.statements[2].text").value("No active medications recorded"))
                .andExpect(jsonPath("$.statements[3].origin").value("records"))
                .andExpect(jsonPath("$.statements[3].text").value("No visits recorded"))
                .andExpect(jsonPath("$.statements[4].origin").value("ai"))
                .andExpect(jsonPath("$.statements[4].text").value(expectedOverview))
                .andExpect(jsonPath("$.statements[4].verified").value(true))
                .andExpect(jsonPath("$.statements[4].sources[0].resourceType").value("Patient"))
                .andExpect(jsonPath("$.statements[4].sources[0].resourceId").value("mock-patient-1"))
                .andExpect(jsonPath("$.statements[4].sources[0].date").value("1970-01-01"))
                .andReturn().getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(body);
        UUID auditLogId = UUID.fromString(json.get("auditLogId").asText());

        // Verify audit log persisted without any patient name or summary text
        AiAuditLog savedAudit = auditLogRepository.findById(auditLogId).orElseThrow();
        assertThat(savedAudit.getSourceReferences()).isEqualTo("Patient/mock-patient-1");
        assertThat(savedAudit.getSourceReferences()).doesNotContain("John");
        assertThat(savedAudit.getSourceReferences()).doesNotContain("Smith");

        // Submit clinician accuracy feedback (accurate = true)
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"auditLogId\":\"" + auditLogId + "\",\"accurate\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.auditLogId").value(auditLogId.toString()))
                .andExpect(jsonPath("$.accurate").value(true));

        // Submit clinician inaccuracy feedback (accurate = false)
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"auditLogId\":\"" + auditLogId + "\",\"accurate\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accurate").value(false));

        List<AiSummaryFeedback> savedFeedback = feedbackRepository.findByPatientIdOrderByCreatedAtDesc(patient1.getId());
        assertThat(savedFeedback).hasSize(2);
    }

    @Test
    @WithMockUser(username = "ai-unassigned@test.com", roles = "STAFF")
    void unassignedStaffCannotSubmitFeedback() throws Exception {
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"auditLogId\":\"" + UUID.randomUUID() + "\",\"accurate\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "ai-provider@test.com", roles = "PROVIDER")
    void feedbackRequiresAuditLogIdAndMatchingPatient() throws Exception {
        // Missing auditLogId -> 400
        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accurate\":true}"))
                .andExpect(status().isBadRequest());

        // Audit log belonging to patient2 cannot be submitted against patient1 -> 400
        AiAuditLog otherPatientLog = auditLogRepository.save(new AiAuditLog(
                "ai-provider@test.com", patient2.getId(), "GENERATE_SUMMARY", "llama3.1:8b", true, null, "Patient/mock-patient-2"));

        mockMvc.perform(post("/api/patients/" + patient1.getId() + "/ai/summary/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"auditLogId\":\"" + otherPatientLog.getId() + "\",\"accurate\":true}"))
                .andExpect(status().isBadRequest());
    }
}
