package com.fhirplatform.clinical;

import com.fhirplatform.appointment.Appointment;
import com.fhirplatform.appointment.AppointmentRepository;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.encounter.EncounterRepository;
import com.fhirplatform.fhir.client.FhirProviderClient;
import com.fhirplatform.fhir.client.FhirProviderFactory;
import com.fhirplatform.fhir.mapper.AppointmentMapper;
import com.fhirplatform.fhir.mapper.EncounterMapper;
import com.fhirplatform.fhir.mapper.MedicationMapper;
import com.fhirplatform.fhir.mapper.ObservationMapper;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.medication.MedicationRepository;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ClinicalService {

    private static final Logger log = LoggerFactory.getLogger(ClinicalService.class);

    private final PatientRepository patientRepository;
    private final EncounterRepository encounterRepository;
    private final ObservationRepository observationRepository;
    private final AppointmentRepository appointmentRepository;
    private final MedicationRepository medicationRepository;
    
    private final FhirProviderFactory fhirProviderFactory;
    
    private final EncounterMapper encounterMapper;
    private final ObservationMapper observationMapper;
    private final AppointmentMapper appointmentMapper;
    private final MedicationMapper medicationMapper;

    public ClinicalService(PatientRepository patientRepository, EncounterRepository encounterRepository,
                           ObservationRepository observationRepository, AppointmentRepository appointmentRepository,
                           MedicationRepository medicationRepository, FhirProviderFactory fhirProviderFactory,
                           EncounterMapper encounterMapper, ObservationMapper observationMapper,
                           AppointmentMapper appointmentMapper, MedicationMapper medicationMapper) {
        this.patientRepository = patientRepository;
        this.encounterRepository = encounterRepository;
        this.observationRepository = observationRepository;
        this.appointmentRepository = appointmentRepository;
        this.medicationRepository = medicationRepository;
        this.fhirProviderFactory = fhirProviderFactory;
        this.encounterMapper = encounterMapper;
        this.observationMapper = observationMapper;
        this.appointmentMapper = appointmentMapper;
        this.medicationMapper = medicationMapper;
    }

    @Transactional(readOnly = true)
    public List<Encounter> getEncounters(UUID patientId) {
        return encounterRepository.findByPatientIdOrderByStartTimeDesc(patientId);
    }

    @Transactional(readOnly = true)
    public List<Observation> getObservations(UUID patientId) {
        return observationRepository.findByPatientIdOrderByEffectiveTimeDesc(patientId);
    }

    @Transactional(readOnly = true)
    public List<Appointment> getAppointments(UUID patientId) {
        return appointmentRepository.findByPatientIdOrderByStartTimeDesc(patientId);
    }

    @Transactional(readOnly = true)
    public List<Medication> getMedications(UUID patientId) {
        return medicationRepository.findByPatientIdOrderByAuthoredOnDesc(patientId);
    }

    @Transactional
    public void syncClinicalData(UUID patientId) {
        log.info("Syncing clinical data for patient ID: {}", patientId);
        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));
        
        FhirProviderClient client = fhirProviderFactory.getDefaultClient();
        FhirSearchCriteria criteria = new FhirSearchCriteria();
        criteria.setPatientId(patient.getFhirId());
        
        // Sync Encounters
        FhirSearchResult<org.hl7.fhir.r4.model.Encounter> encounters = client.searchEncounters(criteria);
        for (org.hl7.fhir.r4.model.Encounter fhirEncounter : encounters.resources()) {
            Optional<Encounter> existing = encounterRepository.findByFhirId(fhirEncounter.getIdElement().getIdPart());
            if (existing.isEmpty()) {
                Encounter mapped = encounterMapper.mapToInternal(fhirEncounter, patient);
                encounterRepository.save(mapped);
            } else {
                Encounter enc = existing.get();
                enc.setStatus(fhirEncounter.hasStatus() ? fhirEncounter.getStatus().toCode() : enc.getStatus());
                enc.setLastSyncedAt(Instant.now());
                encounterRepository.save(enc);
            }
        }
        
        // Sync Observations
        FhirSearchResult<org.hl7.fhir.r4.model.Observation> observations = client.searchObservations(criteria);
        for (org.hl7.fhir.r4.model.Observation fhirObs : observations.resources()) {
            Optional<Observation> existing = observationRepository.findByFhirId(fhirObs.getIdElement().getIdPart());
            if (existing.isEmpty()) {
                // To keep it simple, we don't map to a specific encounter here unless we parse the reference
                Observation mapped = observationMapper.mapToInternal(fhirObs, patient, null);
                observationRepository.save(mapped);
            }
        }
        
        // Sync Appointments
        FhirSearchResult<org.hl7.fhir.r4.model.Appointment> appointments = client.searchAppointments(criteria);
        for (org.hl7.fhir.r4.model.Appointment fhirAppt : appointments.resources()) {
            Optional<Appointment> existing = appointmentRepository.findByFhirId(fhirAppt.getIdElement().getIdPart());
            if (existing.isEmpty()) {
                Appointment mapped = appointmentMapper.mapToInternal(fhirAppt, patient);
                appointmentRepository.save(mapped);
            }
        }
        
        // Sync Medications
        FhirSearchResult<org.hl7.fhir.r4.model.MedicationRequest> medications = client.searchMedications(criteria);
        for (org.hl7.fhir.r4.model.MedicationRequest fhirMed : medications.resources()) {
            Optional<Medication> existing = medicationRepository.findByFhirId(fhirMed.getIdElement().getIdPart());
            if (existing.isEmpty()) {
                Medication mapped = medicationMapper.mapToInternal(fhirMed, patient);
                medicationRepository.save(mapped);
            }
        }
    }
}
