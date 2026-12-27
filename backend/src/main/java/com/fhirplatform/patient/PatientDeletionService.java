package com.fhirplatform.patient;

import com.fhirplatform.ai.AiAuditLogRepository;
import com.fhirplatform.ai.AiSummaryAsyncService;
import com.fhirplatform.ai.AiSummaryCacheRepository;
import com.fhirplatform.ai.AiSummaryFeedbackRepository;
import com.fhirplatform.allergy.AllergyRepository;
import com.fhirplatform.appointment.AppointmentRepository;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.condition.ConditionRepository;
import com.fhirplatform.encounter.EncounterRepository;
import com.fhirplatform.medication.MedicationRepository;
import com.fhirplatform.observation.ObservationRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import com.fhirplatform.security.UserPatientAssignmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Permanently erases a patient and all associated clinical records, AI summary cache,
 * AI audit logs, clinician feedback, consent records, and user assignments (ADMIN only),
 * leaving only a single metadata-only deletion audit entry containing no patient content.
 */
@Service
public class PatientDeletionService {

    private final PatientAuthorizationService authorizationService;
    private final PatientRepository patientRepository;
    private final EncounterRepository encounterRepository;
    private final ObservationRepository observationRepository;
    private final MedicationRepository medicationRepository;
    private final AppointmentRepository appointmentRepository;
    private final ConditionRepository conditionRepository;
    private final AllergyRepository allergyRepository;
    private final UserPatientAssignmentRepository assignmentRepository;
    private final PatientConsentRepository consentRepository;
    private final AiSummaryFeedbackRepository feedbackRepository;
    private final AiSummaryCacheRepository summaryCacheRepository;
    private final AiAuditLogRepository aiAuditLogRepository;
    private final AiSummaryAsyncService asyncSummaryService;
    private final PatientAccessAuditService accessAuditService;

    public PatientDeletionService(
            PatientAuthorizationService authorizationService,
            PatientRepository patientRepository,
            EncounterRepository encounterRepository,
            ObservationRepository observationRepository,
            MedicationRepository medicationRepository,
            AppointmentRepository appointmentRepository,
            ConditionRepository conditionRepository,
            AllergyRepository allergyRepository,
            UserPatientAssignmentRepository assignmentRepository,
            PatientConsentRepository consentRepository,
            AiSummaryFeedbackRepository feedbackRepository,
            AiSummaryCacheRepository summaryCacheRepository,
            AiAuditLogRepository aiAuditLogRepository,
            AiSummaryAsyncService asyncSummaryService,
            PatientAccessAuditService accessAuditService) {
        this.authorizationService = authorizationService;
        this.patientRepository = patientRepository;
        this.encounterRepository = encounterRepository;
        this.observationRepository = observationRepository;
        this.medicationRepository = medicationRepository;
        this.appointmentRepository = appointmentRepository;
        this.conditionRepository = conditionRepository;
        this.allergyRepository = allergyRepository;
        this.assignmentRepository = assignmentRepository;
        this.consentRepository = consentRepository;
        this.feedbackRepository = feedbackRepository;
        this.summaryCacheRepository = summaryCacheRepository;
        this.aiAuditLogRepository = aiAuditLogRepository;
        this.asyncSummaryService = asyncSummaryService;
        this.accessAuditService = accessAuditService;
    }

    @Transactional
    public void deletePatientCompletely(UUID patientId, String adminEmail) {
        authorizationService.requireAdmin(adminEmail);

        if (!patientRepository.existsById(patientId)) {
            throw new ResourceNotFoundException("Patient not found");
        }

        // Evict any in-memory async summary job state first
        asyncSummaryService.evictPatientState(patientId);

        // Delete dependent records explicitly (works identically across PostgreSQL and H2)
        feedbackRepository.deleteByPatientId(patientId);
        summaryCacheRepository.deleteByPatientId(patientId);
        aiAuditLogRepository.deleteByPatientId(patientId);
        consentRepository.deleteByPatientId(patientId);
        assignmentRepository.deleteByPatientId(patientId);
        observationRepository.deleteByPatientId(patientId);
        encounterRepository.deleteByPatientId(patientId);
        medicationRepository.deleteByPatientId(patientId);
        appointmentRepository.deleteByPatientId(patientId);
        conditionRepository.deleteByPatientId(patientId);
        allergyRepository.deleteByPatientId(patientId);

        patientRepository.deleteById(patientId);
        patientRepository.flush();

        // Persist a single metadata-only deletion audit entry (no patient name, FHIR ID, or clinical content)
        accessAuditService.record(adminEmail, patientId, "DELETE_PATIENT", "DELETED");
    }
}
