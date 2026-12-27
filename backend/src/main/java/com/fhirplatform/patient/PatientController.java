package com.fhirplatform.patient;

import com.fhirplatform.common.dto.PagedResponse;
import com.fhirplatform.patient.dto.PatientConsentDto;
import com.fhirplatform.patient.dto.PatientListItemDto;
import com.fhirplatform.patient.dto.UpdateConsentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/patients")
@Tag(name = "Patients", description = "Patient management APIs")
@SecurityRequirement(name = "bearerAuth")
public class PatientController {

    private final PatientService patientService;
    private final PatientConsentService consentService;

    public PatientController(PatientService patientService, PatientConsentService consentService) {
        this.patientService = patientService;
        this.consentService = consentService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "List accessible patients", description = "Returns a paginated, searchable list of patients accessible to the authenticated user, including allergy counts and last visit dates.")
    public ResponseEntity<PagedResponse<PatientListItemDto>> getAllPatients(
            @RequestParam(name = "search", required = false) String search,
            @PageableDefault(size = 20, sort = {"lastName", "firstName"}, direction = Sort.Direction.ASC) Pageable pageable,
            Authentication authentication) {
        Page<PatientListItemDto> patients = patientService.getPatientList(authentication.getName(), search, pageable);
        return ResponseEntity.ok(PagedResponse.of(patients));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get a patient by local ID", description = "Returns a single patient by their local UUID if authorized.")
    public ResponseEntity<Patient> getPatient(@PathVariable UUID id, Authentication authentication) {
        return patientService.getPatientById(authentication.getName(), id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/fhir/{fhirId}")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get a patient by FHIR ID", description = "Returns a single patient by their upstream FHIR ID if authorized.")
    public ResponseEntity<Patient> getPatientByFhirId(@PathVariable String fhirId, Authentication authentication) {
        return patientService.getPatientByFhirId(authentication.getName(), fhirId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/fhir/{fhirId}/sync")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Force sync a patient from FHIR", description = "Fetches the latest patient data from the FHIR provider and updates the local cache.")
    public ResponseEntity<Patient> syncPatient(@PathVariable String fhirId, Authentication authentication) {
        Patient syncedPatient = patientService.forceSync(authentication.getName(), fhirId);
        return ResponseEntity.ok(syncedPatient);
    }

    @PostMapping("/sync")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Force bulk sync of master patient index", description = "Fetches the latest patient data from the FHIR provider and updates the local cache for all patients (ADMIN only).")
    public ResponseEntity<Map<String, Integer>> syncAllPatients(Authentication authentication) {
        int syncedCount = patientService.forceSyncAll(authentication.getName());
        return ResponseEntity.ok(Map.of("synced", syncedCount));
    }

    @GetMapping("/{id}/consent")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get patient consent status", description = "Returns whether pilot consent has been recorded for this patient.")
    public ResponseEntity<PatientConsentDto> getPatientConsent(@PathVariable UUID id, Authentication authentication) {
        return ResponseEntity.ok(consentService.getConsent(authentication.getName(), id));
    }

    @PutMapping("/{id}/consent")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Record or update patient consent", description = "Records per-patient consent status, date, recording clinician, and optional note.")
    public ResponseEntity<PatientConsentDto> updatePatientConsent(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateConsentRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(consentService.updateConsent(authentication.getName(), id, request));
    }
}
