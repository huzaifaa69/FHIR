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

    @Autowired
    private PatientConsentRepository patientConsentRepository;

    @Autowired
    private PatientAccessAuditLogRepository patientAccessAuditLogRepository;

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

    @Test
    void testSaveAndRetrieveConsentAndAccessAuditInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-consent", "Consent", "Patient", LocalDate.of(1982, 7, 19), "female")
        );
        Instant now = Instant.now();
        patientConsentRepository.save(new PatientConsent(
                patient, true, now, "provider@clinic.test", "Signed paper pilot consent form"));
        PatientAccessAuditLog audit = patientAccessAuditLogRepository.save(
                new PatientAccessAuditLog("provider@clinic.test", patient.getId(), "VIEW_PATIENT", "ALLOWED"));

        PatientConsent reloadedConsent = patientConsentRepository.findByPatientId(patient.getId()).orElseThrow();
        assertThat(reloadedConsent.isConsentRecorded()).isTrue();
        assertThat(reloadedConsent.getRecordedBy()).isEqualTo("provider@clinic.test");
        assertThat(reloadedConsent.getNote()).isEqualTo("Signed paper pilot consent form");

        assertThat(patientAccessAuditLogRepository.findById(audit.getId())).isPresent();
    }

    @Test
    void testCompressedPgDumpBackupAndRestoreRoundTripInPostgres() throws Exception {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-backup-rt", "Backup", "Restore", LocalDate.of(1977, 11, 2), "male")
        );
        patientConsentRepository.save(new PatientConsent(
                patient, true, Instant.now(), "admin@clinic.test", "Backup verification consent"));

        // 1. Dump compressed backup inside the PostgreSQL container (same command as scripts/backup.ps1)
        var dumpResult = postgres.execInContainer(
                "sh", "-c",
                "pg_dump --clean --if-exists --no-owner --no-privileges -U test -d fhirtest | gzip > /tmp/roundtrip.sql.gz && test -s /tmp/roundtrip.sql.gz"
        );
        assertThat(dumpResult.getExitCode())
                .as("pg_dump stderr: %s", dumpResult.getStderr())
                .isEqualTo(0);

        // 2. Delete the patient from the live database to simulate data loss
        patientRepository.deleteById(patient.getId());
        patientRepository.flush();
        assertThat(patientRepository.findByFhirId("test-fhir-backup-rt")).isEmpty();

        // 3. Restore from the compressed backup (same pipeline as scripts/restore.ps1)
        var restoreResult = postgres.execInContainer(
                "sh", "-c",
                "gunzip -c /tmp/roundtrip.sql.gz | psql -v ON_ERROR_STOP=1 -U test -d fhirtest && rm -f /tmp/roundtrip.sql.gz"
        );
        assertThat(restoreResult.getExitCode())
                .as("psql restore stderr: %s", restoreResult.getStderr())
                .isEqualTo(0);

        // 4. Confirm both the patient and its consent record were fully restored
        Patient restored = patientRepository.findByFhirId("test-fhir-backup-rt").orElseThrow();
        assertThat(restored.getFirstName()).isEqualTo("Backup");
        assertThat(restored.getLastName()).isEqualTo("Restore");
        assertThat(patientConsentRepository.existsByPatientIdAndConsentRecordedTrue(restored.getId())).isTrue();
    }
}
