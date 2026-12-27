package com.fhirplatform.patient.dto;

import com.fhirplatform.patient.PatientConsent;

import java.time.Instant;
import java.util.UUID;

public record PatientConsentDto(
        UUID patientId,
        boolean consentRecorded,
        Instant consentDate,
        String recordedBy,
        String note,
        Instant updatedAt
) {
    public static PatientConsentDto fromEntity(PatientConsent entity) {
        return new PatientConsentDto(
                entity.getPatient().getId(),
                entity.isConsentRecorded(),
                entity.getConsentDate(),
                entity.getRecordedBy(),
                entity.getNote(),
                entity.getUpdatedAt()
        );
    }

    public static PatientConsentDto unrecorded(UUID patientId) {
        return new PatientConsentDto(patientId, false, null, null, null, null);
    }
}
