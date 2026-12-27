package com.fhirplatform.clinical;

import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.appointment.Appointment;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.patient.PatientConsentService;
import com.fhirplatform.security.PatientAuthorizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/patients/{patientId}/clinical")
@Tag(name = "Clinical Data", description = "Clinical data management APIs for a patient")
@SecurityRequirement(name = "bearerAuth")
public class ClinicalController {

    private final ClinicalService clinicalService;
    private final PatientAuthorizationService authorizationService;
    private final PatientConsentService consentService;

    public ClinicalController(ClinicalService clinicalService,
                              PatientAuthorizationService authorizationService,
                              PatientConsentService consentService) {
        this.clinicalService = clinicalService;
        this.authorizationService = authorizationService;
        this.consentService = consentService;
    }

    @GetMapping("/encounters")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get encounters", description = "List all encounters for a patient.")
    public ResponseEntity<List<Encounter>> getEncounters(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getEncounters(patientId));
    }

    @GetMapping("/observations")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get observations", description = "List all observations (vitals/labs) for a patient.")
    public ResponseEntity<List<Observation>> getObservations(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getObservations(patientId));
    }

    @GetMapping("/appointments")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get appointments", description = "List all appointments for a patient.")
    public ResponseEntity<List<Appointment>> getAppointments(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getAppointments(patientId));
    }

    @GetMapping("/medications")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get medications", description = "List all medication requests for a patient.")
    public ResponseEntity<List<Medication>> getMedications(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getMedications(patientId));
    }

    @GetMapping("/conditions")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get conditions", description = "List all conditions (diagnoses) for a patient.")
    public ResponseEntity<List<Condition>> getConditions(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getConditions(patientId));
    }

    @GetMapping("/allergies")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Get allergies", description = "List all allergy intolerances for a patient.")
    public ResponseEntity<List<Allergy>> getAllergies(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        consentService.enforceConsentIfRequired(authentication.getName(), patientId, "VIEW_CLINICAL_DATA");
        return ResponseEntity.ok(clinicalService.getAllergies(patientId));
    }

    @PostMapping("/sync")
    @PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")
    @Operation(summary = "Force sync clinical data", description = "Fetches the latest clinical data from FHIR and updates local cache.")
    public ResponseEntity<Void> syncClinicalData(@PathVariable UUID patientId, Authentication authentication) {
        authorizationService.checkAccess(authentication.getName(), patientId);
        clinicalService.syncClinicalData(patientId);
        return ResponseEntity.ok().build();
    }
}
