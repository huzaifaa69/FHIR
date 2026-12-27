package com.fhirplatform.patient;

import com.fhirplatform.common.exception.ConsentRequiredException;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.patient.dto.PatientConsentDto;
import com.fhirplatform.patient.dto.UpdateConsentRequest;
import com.fhirplatform.security.PatientAuthorizationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Manages per-patient pilot consent status and enforces {@code pilot.require-consent}.
 */
@Service
public class PatientConsentService {

    private final PatientConsentRepository consentRepository;
    private final PatientRepository patientRepository;
    private final PatientAuthorizationService authorizationService;
    private final PatientAccessAuditService accessAuditService;
    private final boolean requireConsent;

    public PatientConsentService(
            PatientConsentRepository consentRepository,
            PatientRepository patientRepository,
            PatientAuthorizationService authorizationService,
            PatientAccessAuditService accessAuditService,
            @Value("${pilot.require-consent:false}") boolean requireConsent) {
        this.consentRepository = consentRepository;
        this.patientRepository = patientRepository;
        this.authorizationService = authorizationService;
        this.accessAuditService = accessAuditService;
        this.requireConsent = requireConsent;
    }

    public boolean isConsentRequired() {
        return requireConsent;
    }

    @Transactional(readOnly = true)
    public PatientConsentDto getConsent(String username, UUID patientId) {
        authorizationService.checkAccess(username, patientId);
        if (!patientRepository.existsById(patientId)) {
            throw new ResourceNotFoundException("Patient not found");
        }
        return consentRepository.findByPatientId(patientId)
                .map(PatientConsentDto::fromEntity)
                .orElseGet(() -> PatientConsentDto.unrecorded(patientId));
    }

    @Transactional
    public PatientConsentDto updateConsent(String username, UUID patientId, UpdateConsentRequest request) {
        authorizationService.checkAccess(username, patientId);
        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));

        boolean recorded = Boolean.TRUE.equals(request.consentRecorded());
        Instant now = Instant.now();
        Instant effectiveConsentDate = recorded
                ? (request.consentDate() != null ? request.consentDate() : now)
                : null;
        String cleanNote = request.note() != null ? request.note().trim() : null;

        PatientConsent entity = consentRepository.findByPatientId(patientId)
                .map(existing -> {
                    existing.setConsentRecorded(recorded);
                    existing.setConsentDate(effectiveConsentDate);
                    existing.setRecordedBy(username);
                    existing.setNote(cleanNote);
                    existing.setUpdatedAt(now);
                    return existing;
                })
                .orElseGet(() -> new PatientConsent(patient, recorded, effectiveConsentDate, username, cleanNote));

        PatientConsent saved = consentRepository.save(entity);
        accessAuditService.record(username, patientId, "UPDATE_CONSENT", recorded ? "CONSENT_RECORDED" : "CONSENT_REVOKED");
        return PatientConsentDto.fromEntity(saved);
    }

    /**
     * When {@code pilot.require-consent=true}, blocks access unless consent has been recorded
     * for the patient, recording a metadata-only audit entry before throwing.
     */
    @Transactional(readOnly = true)
    public void enforceConsentIfRequired(String username, UUID patientId, String action) {
        if (!requireConsent) {
            return;
        }
        if (!consentRepository.existsByPatientIdAndConsentRecordedTrue(patientId)) {
            accessAuditService.record(username, patientId, action, "DENIED_NO_CONSENT");
            throw new ConsentRequiredException();
        }
    }
}
