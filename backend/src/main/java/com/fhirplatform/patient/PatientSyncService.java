package com.fhirplatform.patient;

import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.encounter.EncounterRepository;
import com.fhirplatform.fhir.client.FhirProviderClient;
import com.fhirplatform.fhir.client.FhirProviderFactory;
import com.fhirplatform.fhir.mapper.PatientMapper;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Service responsible for syncing data from the FHIR provider into the internal database.
 */
@Service
public class PatientSyncService {

    private static final Logger log = LoggerFactory.getLogger(PatientSyncService.class);

    private final FhirProviderFactory fhirProviderFactory;
    private final PatientRepository patientRepository;
    private final PatientMapper patientMapper;
    // Inject other repositories and mappers here as needed for full sync

    public PatientSyncService(FhirProviderFactory fhirProviderFactory,
                              PatientRepository patientRepository,
                              PatientMapper patientMapper) {
        this.fhirProviderFactory = fhirProviderFactory;
        this.patientRepository = patientRepository;
        this.patientMapper = patientMapper;
    }

    /**
     * Syncs a patient from the active FHIR provider to the local database.
     * @param fhirId The FHIR ID of the patient.
     * @return The local Patient entity.
     */
    @Transactional
    public Patient syncPatient(String fhirId) {
        log.info("Syncing patient with FHIR ID: {}", fhirId);
        FhirProviderClient client = fhirProviderFactory.getDefaultClient();
        
        Optional<org.hl7.fhir.r4.model.Patient> fhirPatientOpt = client.getPatient(fhirId);
        
        if (fhirPatientOpt.isEmpty()) {
            throw new IllegalArgumentException("Patient not found in FHIR provider with ID: " + fhirId);
        }

        org.hl7.fhir.r4.model.Patient fhirPatient = fhirPatientOpt.get();
        Patient mappedPatient = patientMapper.mapToInternal(fhirPatient);
        
        // Check if we already have this patient locally to update them instead of creating a new one
        Optional<Patient> existingOpt = patientRepository.findByFhirId(fhirId);
        if (existingOpt.isPresent()) {
            Patient existing = existingOpt.get();
            existing.setFirstName(mappedPatient.getFirstName());
            existing.setLastName(mappedPatient.getLastName());
            existing.setBirthDate(mappedPatient.getBirthDate());
            existing.setGender(mappedPatient.getGender());
            existing.setActive(mappedPatient.isActive());
            existing.setLastSyncedAt(Instant.now());
            return patientRepository.save(existing);
        } else {
            return patientRepository.save(mappedPatient);
        }
    }

    // TODO: Add methods to sync observations, encounters, etc. for a given patient

    /**
     * Syncs all patients from the active FHIR provider in bulk.
     * @return The number of patients successfully synced.
     */
    @Transactional
    public int syncAllPatients() {
        log.info("Starting bulk sync of Master Patient Index from FHIR provider");
        FhirProviderClient client = fhirProviderFactory.getDefaultClient();
        
        FhirSearchCriteria criteria = new FhirSearchCriteria();
        criteria.setCount(100);
        
        FhirSearchResult<org.hl7.fhir.r4.model.Patient> searchResult = client.searchPatients(criteria);
        
        if (searchResult == null || searchResult.resources() == null) {
            log.warn("FHIR provider returned null search result for bulk patient sync");
            return 0;
        }

        int syncedCount = 0;
        for (org.hl7.fhir.r4.model.Patient fhirPatient : searchResult.resources()) {
            if (fhirPatient == null || !fhirPatient.hasIdElement() || fhirPatient.getIdElement().getIdPart() == null) {
                continue;
            }
            
            try {
                String fhirId = fhirPatient.getIdElement().getIdPart();
                Patient mappedPatient = patientMapper.mapToInternal(fhirPatient);
                
                Optional<Patient> existingOpt = patientRepository.findByFhirId(fhirId);
                if (existingOpt.isPresent()) {
                    Patient existing = existingOpt.get();
                    existing.setFirstName(mappedPatient.getFirstName());
                    existing.setLastName(mappedPatient.getLastName());
                    existing.setBirthDate(mappedPatient.getBirthDate());
                    existing.setGender(mappedPatient.getGender());
                    existing.setActive(mappedPatient.isActive());
                    existing.setLastSyncedAt(Instant.now());
                    patientRepository.save(existing);
                } else {
                    patientRepository.save(mappedPatient);
                }
                syncedCount++;
            } catch (Exception e) {
                log.error("Error syncing individual patient during bulk sync", e);
            }
        }
        
        log.info("Completed bulk sync of Master Patient Index. Synced {} patients.", syncedCount);
        return syncedCount;
    }
}
