package com.fhirplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end integration tests for async single-worker AI summarization,
 * records_hash cache hit/invalidation, failure non-caching, prewarm, and patient ACL.
 * Intentionally NOT @Transactional so the background worker thread sees committed rows.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiSummaryAsyncCacheIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private ObservationRepository observationRepository;

    @Autowired
    private AiSummaryCacheRepository cacheRepository;

    @Autowired
    private AiAuditLogRepository auditLogRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserPatientAssignmentRepository assignmentRepository;

    @Autowired
    private AiSummaryAsyncService asyncService;

    @MockBean
    private LlmProvider llmProvider;

    private Patient patient;
    private Patient secondPatient;

    @BeforeEach
    void setUp() {
        asyncService.clearInMemoryJobs();
        cacheRepository.deleteAllInBatch();
        auditLogRepository.deleteAllInBatch();
        observationRepository.deleteAllInBatch();
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();

        Role adminRole = ensureRole("ADMIN");
        Role providerRole = ensureRole("PROVIDER");
        Role userRole = ensureRole("USER");

        ensureUser("async-admin@test.com", adminRole);
        User assignedProvider = ensureUser("async-provider@test.com", providerRole);
        ensureUser("async-unassigned@test.com", providerRole);
        ensureUser("async-user@test.com", userRole);

        patient = patientRepository.save(new Patient("async-fhir-1", "Ravi", "Kulkarni", LocalDate.of(1972, 4, 10), "male"));
        secondPatient = patientRepository.save(new Patient("async-fhir-2", "Kavitha", "Reddy", LocalDate.of(1981, 9, 22), "female"));

        observationRepository.save(new Observation(
                "async-obs-1", patient, null, "final", "laboratory", "4548-4",
                "Hemoglobin A1c", "7.4", "%", Instant.parse("2026-10-01T10:00:00Z")));

        assignmentRepository.save(new UserPatientAssignment(assignedProvider, patient));
    }

    @AfterEach
    void tearDown() {
        asyncService.clearInMemoryJobs();
        cacheRepository.deleteAllInBatch();
        auditLogRepository.deleteAllInBatch();
        observationRepository.deleteAllInBatch();
        assignmentRepository.deleteAllInBatch();
        patientRepository.deleteAllInBatch();
    }

    @Test
    @WithMockUser(username = "async-provider@test.com", roles = "PROVIDER")
    void asyncStartPollsToReadyThenServesCacheHitWithoutCallingLlmAgain() throws Exception {
        CountDownLatch llmStarted = new CountDownLatch(1);
        CountDownLatch releaseLlm = new CountDownLatch(1);
        int patientAge = java.time.Period.between(
                patient.getBirthDate(), LocalDate.now(java.time.ZoneOffset.UTC)).getYears();
        String expectedIntro = "A " + patientAge + "-year-old male with no active conditions recorded.";

        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generate(anyString())).thenAnswer(inv -> {
            llmStarted.countDown();
            releaseLlm.await(5, TimeUnit.SECONDS);
            return new LlmGenerationResult(expectedIntro, 240, 18, 900L, 8192);
        });

        // 1. Start returns 202 pending
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.cached").value(false))
                .andExpect(jsonPath("$.startedAt").isNotEmpty());

        assertThat(llmStarted.await(5, TimeUnit.SECONDS)).isTrue();

        // 2. Status while running returns pending
        mockMvc.perform(get("/api/patients/" + patient.getId() + "/ai/summary/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pending"));

        // Release worker and poll until ready
        releaseLlm.countDown();
        JsonNode readyPayload = pollUntilTerminalStatus(patient.getId());

        assertThat(readyPayload.get("status").asText()).isEqualTo("ready");
        JsonNode stmts = readyPayload.get("summary").get("statements");
        assertThat(stmts.size()).isEqualTo(6); // 5 code-generated "records" statements (incl. Visits + Latest results) + 1 "ai" statement
        assertThat(stmts.get(0).get("origin").asText()).isEqualTo("records");
        assertThat(stmts.get(0).get("text").asText()).isEqualTo("No allergy information recorded");
        assertThat(stmts.get(0).get("verified").asBoolean()).isTrue();
        assertThat(stmts.get(3).get("origin").asText()).isEqualTo("records");
        assertThat(stmts.get(3).get("text").asText()).isEqualTo("No visits recorded");
        assertThat(stmts.get(4).get("origin").asText()).isEqualTo("records");
        assertThat(stmts.get(4).get("text").asText()).isEqualTo("Hemoglobin A1c 7.4 % on 2026-10-01");
        assertThat(stmts.get(5).get("origin").asText()).isEqualTo("ai");
        assertThat(stmts.get(5).get("text").asText()).isEqualTo(expectedIntro);
        assertThat(stmts.get(5).get("verified").asBoolean()).isTrue();
        assertThat(stmts.get(5).get("sources").get(0).get("resourceType").asText()).isEqualTo("Patient");
        assertThat(stmts.get(5).get("sources").get(0).get("resourceId").asText()).isEqualTo("async-fhir-1");
        for (JsonNode s : stmts) {
            assertThat(s.get("text").asText()).doesNotContain("|");
        }
        assertThat(readyPayload.get("summary").get("auditLogId").asText()).isNotBlank();
        assertThat(readyPayload.get("generatedAt").asText()).isNotBlank();
        assertThat(cacheRepository.findByPatientId(patient.getId())).isPresent();

        // 3. Second /start returns 200 immediately from cache without invoking LLM again
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ready"))
                .andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.summary.cached").value(true))
                .andExpect(jsonPath("$.summary.generatedAt").isNotEmpty())
                .andExpect(jsonPath("$.summary.statements[0].origin").value("records"))
                .andExpect(jsonPath("$.summary.statements[0].text").value("No allergy information recorded"))
                .andExpect(jsonPath("$.summary.statements[3].origin").value("records"))
                .andExpect(jsonPath("$.summary.statements[3].text").value("No visits recorded"))
                .andExpect(jsonPath("$.summary.statements[4].origin").value("records"))
                .andExpect(jsonPath("$.summary.statements[4].text").value("Hemoglobin A1c 7.4 % on 2026-10-01"))
                .andExpect(jsonPath("$.summary.statements[5].origin").value("ai"))
                .andExpect(jsonPath("$.summary.statements[5].text").value(expectedIntro));

        verify(llmProvider, times(1)).generate(anyString());
    }

    @Test
    @WithMockUser(username = "async-provider@test.com", roles = "PROVIDER")
    void addingNewObservationInvalidatesCacheAndTriggersFreshSummary() throws Exception {
        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generate(anyString()))
                .thenReturn(new LlmGenerationResult(
                        "- Hemoglobin A1c is 7.4 % [Observation/async-obs-1 | 2026-10-01].",
                        1000, 30, 1500L, 8192))
                .thenReturn(new LlmGenerationResult(
                        "- Latest Hemoglobin A1c is 6.9 % [Observation/async-obs-2 | 2026-12-01].",
                        1100, 35, 1600L, 8192));

        // Initial generation + cache population
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted());
        assertThat(pollUntilTerminalStatus(patient.getId()).get("status").asText()).isEqualTo("ready");

        // Confirm cache hit before data change
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cached").value(true));

        // Add a new observation -> records_hash changes, invalidating cache!
        observationRepository.save(new Observation(
                "async-obs-2", patient, null, "final", "laboratory", "4548-4",
                "Hemoglobin A1c", "6.9", "%", Instant.parse("2026-12-01T10:00:00Z")));

        // Status reports idle because cached hash no longer matches current records
        mockMvc.perform(get("/api/patients/" + patient.getId() + "/ai/summary/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("idle"));

        // Starting again misses cache -> 202 pending and calls LLM a second time
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("pending"));

        JsonNode updated = pollUntilTerminalStatus(patient.getId());
        assertThat(updated.get("status").asText()).isEqualTo("ready");
        assertThat(updated.get("summary").get("statements").get(4).get("origin").asText()).isEqualTo("records");
        assertThat(updated.get("summary").get("statements").get(4).get("text").asText())
                .isEqualTo("Hemoglobin A1c 6.9 % on 2026-12-01 (earlier: 7.4 on 2026-10-01)");
        assertThat(updated.get("summary").get("statements").get(5).get("origin").asText()).isEqualTo("ai");
        assertThat(updated.get("summary").get("statements").get(5).get("text").asText())
                .isEqualTo("Latest Hemoglobin A1c is 6.9 %.");
        verify(llmProvider, times(2)).generate(anyString());
    }

    @Test
    void recordsHashChangesWhenAllergyConditionOrMedicationChanges() {
        PatientContextBuilder builder = new PatientContextBuilder();
        Patient p = new Patient("hash-p-1", "Test", "Patient", LocalDate.of(1975, 1, 1), "male");
        Instant ts = Instant.parse("2026-11-12T09:00:00Z");

        PatientContext baseCtx = builder.buildContext(p, List.of(), List.of(), List.of(), List.of(), List.of(), null);
        PatientContext withMedCtx = builder.buildContext(
                p,
                List.of(),
                List.of(),
                List.of(new com.fhirplatform.medication.Medication("m-1", p, "active", "order", "1", "Metformin 500 mg", "1-0-1", ts)),
                List.of(),
                List.of(),
                null);
        PatientContext withAllergyCtx = builder.buildContext(
                p,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new com.fhirplatform.allergy.Allergy("a-1", p, "7980", "Penicillin", "active", "high", "Rash", ts)),
                null);

        String baseHash = asyncService.computeRecordsHash(baseCtx);
        String medHash = asyncService.computeRecordsHash(withMedCtx);
        String allergyHash = asyncService.computeRecordsHash(withAllergyCtx);

        assertThat(medHash).isNotEqualTo(baseHash);
        assertThat(allergyHash).isNotEqualTo(baseHash);
        assertThat(allergyHash).isNotEqualTo(medHash);
    }

    @Test
    @WithMockUser(username = "async-provider@test.com", roles = "PROVIDER")
    void regenerateFlagClearsPatientCacheAndGeneratesFreshSummary() throws Exception {
        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generate(anyString()))
                .thenReturn(new LlmGenerationResult(
                        "- Hemoglobin A1c is 7.4 % [Observation/async-obs-1 | 2026-10-01].",
                        1000, 30, 1200L, 8192))
                .thenReturn(new LlmGenerationResult(
                        "- Regenerated summary: Hemoglobin A1c 7.4 % [Observation/async-obs-1 | 2026-10-01].",
                        1000, 35, 1300L, 8192));

        // First generation populates cache
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted());
        assertThat(pollUntilTerminalStatus(patient.getId()).get("status").asText()).isEqualTo("ready");

        // Regenerate clears cache and returns 202 pending
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"regenerate\":true}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("pending"));

        JsonNode regenerated = pollUntilTerminalStatus(patient.getId());
        assertThat(regenerated.get("status").asText()).isEqualTo("ready");
        assertThat(regenerated.get("summary").get("statements").get(5).get("origin").asText()).isEqualTo("ai");
        assertThat(regenerated.get("summary").get("statements").get(5).get("text").asText())
                .isEqualTo("Regenerated summary: Hemoglobin A1c 7.4 %.");
        verify(llmProvider, times(2)).generate(anyString());
    }

    @Test
    @WithMockUser(username = "async-provider@test.com", roles = "PROVIDER")
    void failedJobReturnsFailedStatusAndIsNeverCached() throws Exception {
        when(llmProvider.isAvailable()).thenReturn(false);

        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("pending"));

        JsonNode failed = pollUntilTerminalStatus(patient.getId());
        assertThat(failed.get("status").asText()).isEqualTo("failed");
        assertThat(failed.get("error").asText()).isEqualTo("AI service is currently unavailable.");
        assertThat(failed.get("summary").isNull()).isTrue();

        // Failure MUST NOT be cached
        assertThat(cacheRepository.findByPatientId(patient.getId())).isEmpty();
        assertThat(auditLogRepository.findAll()).anyMatch(l -> !l.isSuccess() && "Provider Error".equals(l.getErrorMessage()));
    }

    @Test
    @WithMockUser(username = "async-unassigned@test.com", roles = "PROVIDER")
    void unassignedUserGets403OnStartStatusAndAdminPrewarm() throws Exception {
        mockMvc.perform(post("/api/patients/" + patient.getId() + "/ai/summary/start")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("Kulkarni"))))
                .andExpect(content().string(not(containsString("async-fhir-1"))));

        mockMvc.perform(get("/api/patients/" + patient.getId() + "/ai/summary/status"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("Kulkarni"))));

        mockMvc.perform(post("/api/admin/ai/summaries/prewarm")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(llmProvider, never()).generate(anyString());
        verify(llmProvider, never()).isAvailable();
    }

    @Test
    @WithMockUser(username = "async-admin@test.com", roles = "ADMIN")
    void adminCanPrewarmAllPatientsIntoCache() throws Exception {
        when(llmProvider.isAvailable()).thenReturn(true);
        when(llmProvider.generate(anyString())).thenReturn(
                new LlmGenerationResult("- No allergy information recorded.", 800, 15, 900L, 8192));

        mockMvc.perform(post("/api/admin/ai/summaries/prewarm")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.queued").value(2))
                .andExpect(jsonPath("$.alreadyCached").value(0));

        assertThat(pollUntilTerminalStatus(patient.getId()).get("status").asText()).isEqualTo("ready");
        assertThat(pollUntilTerminalStatus(secondPatient.getId()).get("status").asText()).isEqualTo("ready");

        // Second prewarm detects both are already cached
        mockMvc.perform(post("/api/admin/ai/summaries/prewarm")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.queued").value(0))
                .andExpect(jsonPath("$.alreadyCached").value(2));
    }

    private JsonNode pollUntilTerminalStatus(UUID patientId) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline) {
            MvcResult res = mockMvc.perform(get("/api/patients/" + patientId + "/ai/summary/status"))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
            String status = json.get("status").asText();
            if (!"pending".equals(status)) {
                return json;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for async AI summary status for patient " + patientId);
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
