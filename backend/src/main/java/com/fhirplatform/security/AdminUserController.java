package com.fhirplatform.security;

import com.fhirplatform.security.dto.PatientAssignmentResponse;
import com.fhirplatform.security.dto.UpdateUserRoleRequest;
import com.fhirplatform.security.dto.UserDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "Admin - User & Access Management", description = "Administrator APIs for patient assignments and user roles")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final PatientAuthorizationService patientAuthorizationService;
    private final AuthService authService;

    public AdminUserController(PatientAuthorizationService patientAuthorizationService,
                               AuthService authService) {
        this.patientAuthorizationService = patientAuthorizationService;
        this.authService = authService;
    }

    @GetMapping
    @Operation(summary = "List all users", description = "Returns all user accounts with their roles (ADMIN only).")
    public ResponseEntity<List<UserDto>> listUsers() {
        return ResponseEntity.ok(authService.listAllUsers());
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

    @PutMapping("/{userId}/role")
    @Operation(summary = "Update a user's role", description = "Changes a user's assigned application role (USER, STAFF, PROVIDER, ADMIN).")
    public ResponseEntity<UserDto> updateUserRole(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRoleRequest request) {
        return ResponseEntity.ok(authService.updateUserRole(userId, request.role()));
    }
}
