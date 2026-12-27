package com.fhirplatform.patient.dto;

import com.fhirplatform.patient.Patient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Enriched patient projection returned by {@code GET /api/patients}, preserving all core
 * Patient fields while adding batch-computed allergy counts and most recent visit date.
 */
public record PatientListItemDto(
        UUID id,
        String fhirId,
        String firstName,
        String lastName,
        LocalDate birthDate,
        String gender,
        boolean active,
        Instant lastSyncedAt,
        long allergyCount,
        long highCriticalityAllergyCount,
        Instant lastVisitDate,
        boolean consentRecorded
) {
    public static PatientListItemDto from(
            Patient patient,
            long allergyCount,
            long highCriticalityAllergyCount,
            Instant lastVisitDate,
            boolean consentRecorded) {
        return new PatientListItemDto(
                patient.getId(),
                patient.getFhirId(),
                patient.getFirstName(),
                patient.getLastName(),
                patient.getBirthDate(),
                patient.getGender(),
                patient.isActive(),
                patient.getLastSyncedAt(),
                allergyCount,
                highCriticalityAllergyCount,
                lastVisitDate,
                consentRecorded
        );
    }
}
