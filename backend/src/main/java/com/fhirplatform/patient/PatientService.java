package com.fhirplatform.patient;

import com.fhirplatform.security.PatientAuthorizationService;
import com.fhirplatform.security.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Service for local CRUD and business logic related to patients.
 * Enforces database-backed patient-level authorization before returning any patient record.
 */
@Service
public class PatientService {

    private final PatientRepository patientRepository;
    private final PatientSyncService patientSyncService;
    private final PatientAuthorizationService authorizationService;

    public PatientService(PatientRepository patientRepository,
                          PatientSyncService patientSyncService,
                          PatientAuthorizationService authorizationService) {
        this.patientRepository = patientRepository;
        this.patientSyncService = patientSyncService;
        this.authorizationService = authorizationService;
    }

    /**
     * Gets a patient by local UUID after verifying patient-level access.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientById(String username, UUID id) {
        authorizationService.checkAccess(username, id);
        return patientRepository.findById(id);
    }

    /**
     * Gets a patient by FHIR ID after verifying patient-level access.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientByFhirId(String username, String fhirId) {
        authorizationService.checkAccessByFhirId(username, fhirId);
        return patientRepository.findByFhirId(fhirId);
    }

    /**
     * Gets patients accessible to the authenticated user with pagination.
     * ADMIN receives all patients; STAFF and PROVIDER receive only assigned patients.
     */
    @Transactional(readOnly = true)
    public Page<Patient> getAllPatients(String username, Pageable pageable) {
        User user = authorizationService.requireClinicalUser(username);
        if (authorizationService.isAdmin(user)) {
            return patientRepository.findAll(pageable);
        }
        return patientRepository.findAssignedToUser(user.getId(), pageable);
    }

    /**
     * Forces a sync for a specific patient by FHIR ID after verifying patient-level access.
     */
    @Transactional
    public Patient forceSync(String username, String fhirId) {
        authorizationService.checkAccessByFhirId(username, fhirId);
        return patientSyncService.syncPatient(fhirId);
    }

    /**
     * Forces a bulk sync of the master patient index from the FHIR provider (ADMIN only).
     */
    @Transactional
    public int forceSyncAll(String username) {
        authorizationService.requireAdmin(username);
        return patientSyncService.syncAllPatients();
    }
}
