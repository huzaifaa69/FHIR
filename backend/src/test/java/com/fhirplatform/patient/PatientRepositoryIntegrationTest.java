package com.fhirplatform.patient;

import com.fhirplatform.ai.AiAuditLog;
import com.fhirplatform.ai.AiAuditLogRepository;
import com.fhirplatform.ai.AiSummaryCache;
import com.fhirplatform.ai.AiSummaryCacheRepository;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.allergy.AllergyRepository;
import com.fhirplatform.common.PostgresIntegrationTest;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.condition.ConditionRepository;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PatientRepositoryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private ObservationRepository observationRepository;

    @Autowired
    private AiAuditLogRepository aiAuditLogRepository;

    @Autowired
    private ConditionRepository conditionRepository;

    @Autowired
    private AllergyRepository allergyRepository;

    @Autowired
    private AiSummaryCacheRepository aiSummaryCacheRepository;

    @Test
    void testSaveAndRetrievePatientInPostgres() {
        Patient patient = new Patient("test-fhir-1", "Integration", "Test", LocalDate.of(1990, 1, 1), "male");
        Patient saved = patientRepository.save(patient);

        assertThat(saved.getId()).isNotNull();

        Optional<Patient> retrieved = patientRepository.findById(saved.getId());
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getFhirId()).isEqualTo("test-fhir-1");
        assertThat(retrieved.get().getFirstName()).isEqualTo("Integration");
    }

    @Test
    void testSaveAndRetrieveLongObservationValueInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-long-obs", "Survey", "Patient", LocalDate.of(1980, 6, 15), "female")
        );
        String longSurveyValue = "Within the last year, have you been afraid of your partner or ex-partner: No; "
                + "Do you feel physically and emotionally safe where you currently live [PRAPARE]: Yes; "
                + "Are you a refugee: No; "
                + "Have you spent more than 2 nights in a row in a jail, prison, detention center, or juvenile correctional facility in past 1 year [PRAPARE]: No";
        assertThat(longSurveyValue.length()).isGreaterThan(255);

        Observation obs = new Observation(
                "pg-long-obs-1", patient, null, "final", "survey", "93025-5",
                "PRAPARE", longSurveyValue, null, Instant.now()
        );
        observationRepository.save(obs);

        Optional<Observation> retrieved = observationRepository.findByFhirId("pg-long-obs-1");
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getValue()).isEqualTo(longSurveyValue);
    }

    @Test
    void testSaveAndRetrieveAiAuditMetricsInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-audit-metrics", "Audit", "Patient", LocalDate.of(1975, 3, 10), "male")
        );

        AiAuditLog entry = new AiAuditLog(
                "provider@demo.com", patient.getId(), "GENERATE_SUMMARY", "llama3.1:8b", true, null, "Patient/test-fhir-audit-metrics"
        );
        entry.setPromptEvalCount(8192);
        entry.setEvalCount(240);
        entry.setDurationMs(54_321L);
        entry.setNumCtx(8192);
        entry.setPromptTruncated(true);

        AiAuditLog saved = aiAuditLogRepository.save(entry);
        AiAuditLog reloaded = aiAuditLogRepository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getPromptEvalCount()).isEqualTo(8192);
        assertThat(reloaded.getEvalCount()).isEqualTo(240);
        assertThat(reloaded.getDurationMs()).isEqualTo(54_321L);
        assertThat(reloaded.getNumCtx()).isEqualTo(8192);
        assertThat(reloaded.getPromptTruncated()).isTrue();
    }

    @Test
    void testSaveAndRetrieveConditionAndAllergyTextInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-cond-alg", "Clinical", "Patient", LocalDate.of(1972, 4, 15), "female")
        );
        String longConditionDisplay = "Type 2 diabetes mellitus without complications, monitored in primary care clinic ".repeat(5);
        String longAllergyReaction = "Generalized urticaria and swelling observed within 30 minutes of oral dose ".repeat(5);
        assertThat(longConditionDisplay.length()).isGreaterThan(255);
        assertThat(longAllergyReaction.length()).isGreaterThan(255);

        Condition savedCond = conditionRepository.save(new Condition(
                "pg-cond-1", patient, "44054006", longConditionDisplay, "active", "confirmed",
                Instant.parse("2022-01-10T00:00:00Z"), Instant.parse("2022-01-11T00:00:00Z")
        ));
        Allergy savedAllergy = allergyRepository.save(new Allergy(
                "pg-alg-1", patient, "7980", "Penicillin", "active", "high",
                longAllergyReaction, Instant.parse("2021-05-05T00:00:00Z")
        ));

        Condition reloadedCond = conditionRepository.findById(savedCond.getId()).orElseThrow();
        Allergy reloadedAllergy = allergyRepository.findById(savedAllergy.getId()).orElseThrow();

        assertThat(reloadedCond.getDisplay()).isEqualTo(longConditionDisplay);
        assertThat(reloadedCond.getClinicalStatus()).isEqualTo("active");
        assertThat(reloadedAllergy.getSubstanceDisplay()).isEqualTo("Penicillin");
        assertThat(reloadedAllergy.getReactionText()).isEqualTo(longAllergyReaction);
    }

    @Test
    void testSaveAndRetrieveAiSummaryCacheInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-cache", "Cached", "Patient", LocalDate.of(1968, 4, 14), "male")
        );
        AiAuditLog audit = aiAuditLogRepository.save(new AiAuditLog(
                "provider@demo.com", patient.getId(), "GENERATE_SUMMARY", "llama3.1:8b", true, null, "Patient/test-fhir-cache"
        ));

        String hash = "a".repeat(64);
        String json = "{\"summary\":\"Cached summary text\",\"cached\":true}";
        aiSummaryCacheRepository.save(new AiSummaryCache(patient, hash, json, audit.getId(), Instant.now()));

        AiSummaryCache reloaded = aiSummaryCacheRepository.findByPatientId(patient.getId()).orElseThrow();
        assertThat(reloaded.getRecordsHash()).isEqualTo(hash);
        assertThat(reloaded.getSummaryJson()).isEqualTo(json);
        assertThat(reloaded.getAuditLogId()).isEqualTo(audit.getId());
    }
}
