package com.fhirplatform.security.dto;

import com.fhirplatform.security.UserPatientAssignment;

import java.time.Instant;
import java.util.UUID;

public record PatientAssignmentResponse(
        UUID id,
        UUID userId,
        UUID patientId,
        Instant createdAt
) {
    public static PatientAssignmentResponse fromEntity(UserPatientAssignment assignment) {
        return new PatientAssignmentResponse(
                assignment.getId(),
                assignment.getUser().getId(),
                assignment.getPatient().getId(),
                assignment.getCreatedAt()
        );
    }
}
