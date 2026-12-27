package com.fhirplatform.patient;

import com.fhirplatform.common.dto.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin - Pilot Data Governance", description = "Administrator APIs for patient data deletion and metadata-only access audit logs")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPatientController {

    private final PatientDeletionService patientDeletionService;
    private final PatientAccessAuditService accessAuditService;

    public AdminPatientController(PatientDeletionService patientDeletionService,
                                  PatientAccessAuditService accessAuditService) {
        this.patientDeletionService = patientDeletionService;
        this.accessAuditService = accessAuditService;
    }

    @DeleteMapping("/patients/{patientId}")
    @Operation(summary = "Permanently delete a patient and all associated records",
               description = "Deletes the patient, clinical records, AI summary cache, feedback, consent, assignments, and AI audit logs, writing a single metadata-only deletion audit entry.")
    public ResponseEntity<Void> deletePatient(@PathVariable UUID patientId, Authentication authentication) {
        patientDeletionService.deletePatientCompletely(patientId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/audit/patient-access")
    @Operation(summary = "List patient access audit logs (metadata only)",
               description = "Returns paginated metadata-only records of who viewed, updated consent for, or deleted which patient and when.")
    public ResponseEntity<PagedResponse<PatientAccessAuditLog>> getPatientAccessAuditLogs(
            @PageableDefault(size = 50) Pageable pageable) {
        Page<PatientAccessAuditLog> page = accessAuditService.getRecentAuditLogs(pageable);
        return ResponseEntity.ok(PagedResponse.of(page));
    }
}
