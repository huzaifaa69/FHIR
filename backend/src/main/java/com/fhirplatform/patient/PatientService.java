package com.fhirplatform.patient;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Service for local CRUD and business logic related to patients.
 */
@Service
public class PatientService {

    private final PatientRepository patientRepository;
    private final PatientSyncService patientSyncService;

    public PatientService(PatientRepository patientRepository, PatientSyncService patientSyncService) {
        this.patientRepository = patientRepository;
        this.patientSyncService = patientSyncService;
    }

    /**
     * Gets a patient by local UUID.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientById(UUID id) {
        return patientRepository.findById(id);
    }

    /**
     * Gets a patient by FHIR ID.
     */
    @Transactional(readOnly = true)
    public Optional<Patient> getPatientByFhirId(String fhirId) {
        return patientRepository.findByFhirId(fhirId);
    }

    /**
     * Gets all patients with pagination.
     */
    @Transactional(readOnly = true)
    public Page<Patient> getAllPatients(Pageable pageable) {
        return patientRepository.findAll(pageable);
    }

    /**
     * Forces a sync for a specific patient by FHIR ID and returns the updated local entity.
     */
    @Transactional
    public Patient forceSync(String fhirId) {
        return patientSyncService.syncPatient(fhirId);
    }
    /**
     * Forces a bulk sync of the master patient index from the FHIR provider.
     */
    @Transactional
    public int forceSyncAll() {
        return patientSyncService.syncAllPatients();
    }
}
