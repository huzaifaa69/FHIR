package com.fhirplatform.fhir.client;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.hl7.fhir.r4.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Adapter for connecting to a ModMed FHIR Server.
 * Activated when fhir.provider=modmed is set in application properties.
 * Uses HAPI FHIR's IGenericClient to communicate with the remote server.
 */
@Component
@ConditionalOnProperty(name = "fhir.provider", havingValue = "modmed")
public class ModMedFhirProviderAdapter implements FhirProviderClient {

    private static final Logger log = LoggerFactory.getLogger(ModMedFhirProviderAdapter.class);

    private final IGenericClient fhirClient;

    public ModMedFhirProviderAdapter(IGenericClient fhirClient) {
        this.fhirClient = fhirClient;
    }

    @Override
    public void configure(com.fhirplatform.fhir.model.FhirConnectionConfig config) {
        // Configuration can be dynamically updated here if needed.
    }

    @Override
    public String getProviderName() {
        return "modmed";
    }

    @Override
    public Optional<Patient> getPatient(String id) {
        log.debug("Fetching ModMed patient with id: {}", id);
        try {
            Patient patient = fhirClient.read()
                    .resource(Patient.class)
                    .withId(id)
                    .execute();
            return Optional.ofNullable(patient);
        } catch (Exception e) {
            log.warn("Error fetching ModMed patient {}: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public FhirSearchResult<Patient> searchPatients(FhirSearchCriteria criteria) {
        Bundle bundle = fhirClient.search()
                .forResource(Patient.class)
                .returnBundle(Bundle.class)
                .execute();
        
        List<Patient> patients = bundle.getEntry().stream()
                .map(e -> (Patient) e.getResource())
                .toList();
        
        return new FhirSearchResult<>(patients, patients.size(), null);
    }

    @Override
    public FhirSearchResult<Observation> searchObservations(FhirSearchCriteria criteria) {
        Bundle bundle = fhirClient.search()
                .forResource(Observation.class)
                .where(Observation.SUBJECT.hasId(criteria.getPatientId()))
                .returnBundle(Bundle.class)
                .execute();

        List<Observation> obs = bundle.getEntry().stream()
                .map(e -> (Observation) e.getResource())
                .toList();

        return new FhirSearchResult<>(obs, obs.size(), null);
    }

    @Override
    public FhirSearchResult<Encounter> searchEncounters(FhirSearchCriteria criteria) {
        Bundle bundle = fhirClient.search()
                .forResource(Encounter.class)
                .where(Encounter.SUBJECT.hasId(criteria.getPatientId()))
                .returnBundle(Bundle.class)
                .execute();

        List<Encounter> encounters = bundle.getEntry().stream()
                .map(e -> (Encounter) e.getResource())
                .toList();

        return new FhirSearchResult<>(encounters, encounters.size(), null);
    }

    @Override
    public FhirSearchResult<Appointment> searchAppointments(FhirSearchCriteria criteria) {
        Bundle bundle = fhirClient.search()
                .forResource(Appointment.class)
                .where(Appointment.ACTOR.hasId(criteria.getPatientId())) // Note: Appointment uses ACTOR for patients in R4 usually
                .returnBundle(Bundle.class)
                .execute();

        List<Appointment> appointments = bundle.getEntry().stream()
                .map(e -> (Appointment) e.getResource())
                .toList();

        return new FhirSearchResult<>(appointments, appointments.size(), null);
    }

    @Override
    public FhirSearchResult<MedicationRequest> searchMedications(FhirSearchCriteria criteria) {
        Bundle bundle = fhirClient.search()
                .forResource(MedicationRequest.class)
                .where(MedicationRequest.SUBJECT.hasId(criteria.getPatientId()))
                .returnBundle(Bundle.class)
                .execute();

        List<MedicationRequest> meds = bundle.getEntry().stream()
                .map(e -> (MedicationRequest) e.getResource())
                .toList();

        return new FhirSearchResult<>(meds, meds.size(), null);
    }
}
