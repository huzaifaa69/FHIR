package com.fhirplatform.security;

import com.fhirplatform.security.dto.PatientAssignmentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "Admin - User & Access Management", description = "Administrator APIs for patient assignments and user roles")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final PatientAuthorizationService patientAuthorizationService;

    public AdminUserController(PatientAuthorizationService patientAuthorizationService) {
        this.patientAuthorizationService = patientAuthorizationService;
    }

    @PostMapping("/{userId}/patients/{patientId}")
    @Operation(summary = "Assign a patient to a user", description = "Grants a STAFF or PROVIDER user access to a specific patient.")
    public ResponseEntity<PatientAssignmentResponse> assignPatient(
            @PathVariable UUID userId,
            @PathVariable UUID patientId) {
        UserPatientAssignment assignment = patientAuthorizationService.assignPatient(userId, patientId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(PatientAssignmentResponse.fromEntity(assignment));
    }

    @DeleteMapping("/{userId}/patients/{patientId}")
    @Operation(summary = "Unassign a patient from a user", description = "Revokes a user's access to a specific patient.")
    public ResponseEntity<Void> unassignPatient(
            @PathVariable UUID userId,
            @PathVariable UUID patientId) {
        patientAuthorizationService.unassignPatient(userId, patientId);
        return ResponseEntity.noContent().build();
    }
}
