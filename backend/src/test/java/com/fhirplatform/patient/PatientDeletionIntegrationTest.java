package com.fhirplatform.patient;

import com.fhirplatform.ai.*;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.allergy.AllergyRepository;
import com.fhirplatform.appointment.Appointment;
import com.fhirplatform.appointment.AppointmentRepository;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.condition.ConditionRepository;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.encounter.EncounterRepository;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.medication.MedicationRepository;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import com.fhirplatform.security.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PatientDeletionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private PatientRepository patientRepository;
    @Autowired private EncounterRepository encounterRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private MedicationRepository medicationRepository;
    @Autowired private AppointmentRepository appointmentRepository;
    @Autowired private ConditionRepository conditionRepository;
    @Autowired private AllergyRepository allergyRepository;
    @Autowired private PatientConsentRepository consentRepository;
    @Autowired private PatientAccessAuditLogRepository accessAuditLogRepository;
    @Autowired private AiAuditLogRepository aiAuditLogRepository;
    @Autowired private AiSummaryCacheRepository aiSummaryCacheRepository;
    @Autowired private AiSummaryFeedbackRepository aiSummaryFeedbackRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserPatientAssignmentRepository assignmentRepository;

    private Patient targetPatient;

    @BeforeEach
    void setUp() {
        aiSummaryFeedbackRepository.deleteAll();
        aiSummaryCacheRepository.deleteAll();
        aiAuditLogRepository.deleteAll();
        accessAuditLogRepository.deleteAll();
        consentRepository.deleteAll();
        assignmentRepository.deleteAll();
        observationRepository.deleteAll();
        encounterRepository.deleteAll();
        medicationRepository.deleteAll();
        appointmentRepository.deleteAll();
        conditionRepository.deleteAll();
        allergyRepository.deleteAll();
        patientRepository.deleteAll();

        Role adminRole = roleRepository.findByName("ADMIN")
                .orElseGet(() -> roleRepository.save(new Role("ADMIN", "Admin")));
        Role providerRole = roleRepository.findByName("PROVIDER")
                .orElseGet(() -> roleRepository.save(new Role("PROVIDER", "Provider")));

        userRepository.findByEmail("del-admin@clinic.test")
                .orElseGet(() -> {
                    User u = new User("del-admin@clinic.test", "hash", "Admin", "Clinic");
                    u.addRole(adminRole);
                    return userRepository.save(u);
                });
        User provider = userRepository.findByEmail("del-provider@clinic.test")
                .orElseGet(() -> {
                    User u = new User("del-provider@clinic.test", "hash", "Dr", "Clinic");
                    u.addRole(providerRole);
                    return userRepository.save(u);
                });

        targetPatient = patientRepository.save(
                new Patient("del-fhir-99", "Suresh", "Reddy", LocalDate.of(1965, 2, 10), "male"));
        Instant now = Instant.parse("2026-11-01T10:00:00Z");

        Encounter enc = encounterRepository.save(
                new Encounter("del-enc-1", targetPatient, "finished", "AMB", now, now.plusSeconds(1200)));
        observationRepository.save(
                new Observation("del-obs-1", targetPatient, enc, "final", "laboratory", "4548-4", "Hemoglobin A1c", "7.4", "%", now));
        medicationRepository.save(
                new Medication("del-med-1", targetPatient, "active", "order", "860975", "Metformin 500 mg", "1-0-1 after food", now));
        appointmentRepository.save(
                new Appointment("del-appt-1", targetPatient, "booked", "OPD Review", now.plusSeconds(86400), now.plusSeconds(88200)));
        conditionRepository.save(
                new Condition("del-cond-1", targetPatient, "44054006", "Type 2 diabetes mellitus", "active", "confirmed", now, now));
        allergyRepository.save(
                new Allergy("del-alg-1", targetPatient, "7980", "Penicillin", "active", "high", "Rash", now));
        consentRepository.save(
                new PatientConsent(targetPatient, true, now, "del-provider@clinic.test", "Signed pilot form"));
        assignmentRepository.save(new UserPatientAssignment(provider, targetPatient));

        AiAuditLog aiLog = aiAuditLogRepository.save(
                new AiAuditLog("del-provider@clinic.test", targetPatient.getId(), "GENERATE_SUMMARY", "llama3.1:8b", true, null, "Observation/del-obs-1"));
        aiSummaryCacheRepository.save(
                new AiSummaryCache(targetPatient, "hash123456", "{\"summary\":\"cached\"}", aiLog.getId(), now));
        aiSummaryFeedbackRepository.save(
                new AiSummaryFeedback(aiLog.getId(), targetPatient, "del-provider@clinic.test", true));
    }

    @AfterEach
    void tearDown() {
        aiSummaryFeedbackRepository.deleteAll();
        aiSummaryCacheRepository.deleteAll();
        aiAuditLogRepository.deleteAll();
        accessAuditLogRepository.deleteAll();
        consentRepository.deleteAll();
        assignmentRepository.deleteAll();
        observationRepository.deleteAll();
        encounterRepository.deleteAll();
        medicationRepository.deleteAll();
        appointmentRepository.deleteAll();
        conditionRepository.deleteAll();
        allergyRepository.deleteAll();
        patientRepository.deleteAll();
    }

    @Test
    @WithMockUser(username = "del-provider@clinic.test", roles = "PROVIDER")
    void nonAdminCannotDeletePatient() throws Exception {
        mockMvc.perform(delete("/api/admin/patients/" + targetPatient.getId()).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(patientRepository.findById(targetPatient.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "del-admin@clinic.test", roles = "ADMIN")
    void adminDeletionErasesAllPatientRecordsAndWritesNonPhiAuditEntry() throws Exception {
        UUID patientId = targetPatient.getId();

        mockMvc.perform(delete("/api/admin/patients/" + patientId).with(csrf()))
                .andExpect(status().isNoContent());

        // Confirm NOTHING remains across every patient-scoped table
        assertThat(patientRepository.findById(patientId)).isEmpty();
        assertThat(encounterRepository.findByPatientIdOrderByStartTimeDesc(patientId)).isEmpty();
        assertThat(observationRepository.findByPatientIdOrderByEffectiveTimeDesc(patientId)).isEmpty();
        assertThat(medicationRepository.findByPatientIdOrderByAuthoredOnDesc(patientId)).isEmpty();
        assertThat(appointmentRepository.findByPatientIdOrderByStartTimeDesc(patientId)).isEmpty();
        assertThat(conditionRepository.findByPatientIdOrderByRecordedDateDesc(patientId)).isEmpty();
        assertThat(allergyRepository.findByPatientIdOrderByRecordedDateDesc(patientId)).isEmpty();
        assertThat(consentRepository.findByPatientId(patientId)).isEmpty();
        assertThat(assignmentRepository.findByPatientId(patientId)).isEmpty();
        assertThat(aiSummaryCacheRepository.findByPatientId(patientId)).isEmpty();
        assertThat(aiSummaryFeedbackRepository.findByPatientIdOrderByCreatedAtDesc(patientId)).isEmpty();
        assertThat(aiAuditLogRepository.findByPatientId(patientId)).isEmpty();

        // Confirm metadata-only deletion audit entry exists and contains NO patient content
        List<PatientAccessAuditLog> auditLogs = accessAuditLogRepository.findByPatientIdOrderByCreatedAtDesc(patientId);
        assertThat(auditLogs).hasSize(1);
        PatientAccessAuditLog deletionLog = auditLogs.get(0);
        assertThat(deletionLog.getUserEmail()).isEqualTo("del-admin@clinic.test");
        assertThat(deletionLog.getPatientId()).isEqualTo(patientId);
        assertThat(deletionLog.getAction()).isEqualTo("DELETE_PATIENT");
        assertThat(deletionLog.getOutcome()).isEqualTo("DELETED");
        assertThat(deletionLog.getCreatedAt()).isNotNull();
        // Verify no patient PHI fields exist on the audit entry string representation
        String serialized = deletionLog.getAction() + "|" + deletionLog.getOutcome() + "|" + deletionLog.getUserEmail();
        assertThat(serialized).doesNotContain("Suresh", "Reddy", "del-fhir-99", "Penicillin", "Metformin");
    }
}
