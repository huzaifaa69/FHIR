package com.fhirplatform.patient;

import com.fhirplatform.ai.LlmGenerationResult;
import com.fhirplatform.ai.LlmProvider;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import com.fhirplatform.security.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "pilot.require-consent=true")
class PatientConsentAndAuditIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private ObservationRepository observationRepository;

    @Autowired
    private PatientConsentRepository consentRepository;

    @Autowired
    private PatientAccessAuditLogRepository accessAuditLogRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @MockBean
    private LlmProvider llmProvider;

    private Patient patient;

    @BeforeEach
    void setUp() {
        accessAuditLogRepository.deleteAll();
        consentRepository.deleteAll();
        observationRepository.deleteAll();
        assignmentRepository.deleteAll();
        patientRepository.deleteAll();

        Role providerRole = roleRepository.findByName("PROVIDER")
                .orElseGet(() -> roleRepository.save(new Role("PROVIDER", "Provider")));
        Role adminRole = roleRepository.findByName("ADMIN")
                .orElseGet(() -> roleRepository.save(new Role("ADMIN", "Admin")));

        User provider = userRepository.findByEmail("consent-provider@clinic.test")
                .orElseGet(() -> {
                    User u = new User("consent-provider@clinic.test", "hash", "Dr", "Consent");
                    u.addRole(providerRole);
                    return userRepository.save(u);
                });
        userRepository.findByEmail("consent-admin@clinic.test")
                .orElseGet(() -> {
                    User u = new User("consent-admin@clinic.test", "hash", "Admin", "Clinic");
                    u.addRole(adminRole);
                    return userRepository.save(u);
                });

        patient = patientRepository.save(
                new Patient("pilot-consent-1", "Meera", "Nair", LocalDate.of(1978, 6, 12), "female"));
        observationRepository.save(new Observation(
                "pilot-obs-1", patient, null, "final", "vital-signs", "8867-4", "Pulse", "74", "/min",
                Instant.parse("2026-10-01T09:00:00Z")));
        assignmentRepository.save(new UserPatientAssignment(provider, patient));

        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generate(anyString())).thenReturn(
                new LlmGenerationResult("Pulse was 74 /min [Observation/pilot-obs-1 | 2026-10-01].", 100, 20, 120L, 8192));
    }

    @AfterEach
    void tearDown() {
        accessAuditLogRepository.deleteAll();
        consentRepository.deleteAll();
        observationRepository.deleteAll();
        assignmentRepository.deleteAll();
        patientRepository.deleteAll();
    }

    @Test
    @WithMockUser(username = "consent-provider@clinic.test", roles = "PROVIDER")
    void refusesPatientDetailClinicalAndAiUntilConsentRecordedAndAuditsViews() throws Exception {
        // 1. Before consent: patient detail, clinical data, and AI endpoints refuse with 403 CONSENT_REQUIRED
        mockMvc.perform(get("/api/patients/" + patient.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        mockMvc.perform(get("/api/patients/" + patient.getId() + "/clinical/observations"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        mockMvc.perform(get("/api/patients/" + patient.getId() + "/ai/summary/status"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        // LLM must never have been called while consent was missing
        verify(llmProvider, never()).generate(anyString());
        verify(llmProvider, never()).generateText(anyString());

        // Denied access attempts are audited (metadata only)
        List<PatientAccessAuditLog> deniedLogs = accessAuditLogRepository.findByPatientIdOrderByCreatedAtDesc(patient.getId());
        assertThat(deniedLogs).anyMatch(l -> "VIEW_PATIENT".equals(l.getAction()) && "DENIED_NO_CONSENT".equals(l.getOutcome()));
        assertThat(deniedLogs).anyMatch(l -> "AI_SUMMARY".equals(l.getAction()) && "DENIED_NO_CONSENT".equals(l.getOutcome()));

        // 2. Consent status endpoint is readable even before consent is recorded
        mockMvc.perform(get("/api/patients/" + patient.getId() + "/consent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentRecorded").value(false));

        // 3. Record consent with note
        mockMvc.perform(put("/api/patients/" + patient.getId() + "/consent")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consentRecorded\":true,\"note\":\"Signed clinic pilot consent form #104\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentRecorded").value(true))
                .andExpect(jsonPath("$.recordedBy").value("consent-provider@clinic.test"))
                .andExpect(jsonPath("$.consentDate").isNotEmpty())
                .andExpect(jsonPath("$.note").value("Signed clinic pilot consent form #104"));

        // 4. Now patient detail, clinical data, and AI summary succeed and log VIEW_PATIENT ALLOWED
        mockMvc.perform(get("/api/patients/" + patient.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fhirId").value("pilot-consent-1"));

        mockMvc.perform(get("/api/patients/" + patient.getId() + "/clinical/observations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        List<PatientAccessAuditLog> allLogs = accessAuditLogRepository.findByPatientIdOrderByCreatedAtDesc(patient.getId());
        assertThat(allLogs).anyMatch(l ->
                "consent-provider@clinic.test".equals(l.getUserEmail())
                        && "VIEW_PATIENT".equals(l.getAction())
                        && "ALLOWED".equals(l.getOutcome())
                        && l.getCreatedAt() != null);
    }

    @Test
    @WithMockUser(username = "consent-admin@clinic.test", roles = "ADMIN")
    void adminCanViewPatientAccessAuditLogs() throws Exception {
        mockMvc.perform(get("/api/admin/audit/patient-access"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    @WithMockUser(username = "consent-provider@clinic.test", roles = "PROVIDER")
    void nonAdminCannotViewPatientAccessAuditLogs() throws Exception {
        mockMvc.perform(get("/api/admin/audit/patient-access"))
                .andExpect(status().isForbidden());
    }
}
