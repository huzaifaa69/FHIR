package com.fhirplatform.fhir.client;

import com.fhirplatform.fhir.model.FhirConnectionConfig;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.hl7.fhir.r4.model.*;

import java.util.Optional;

/**
 * Interface that all FHIR providers (Mock, Remote FHIR R4) must implement.
 * Exposes core clinical data retrieval operations using HAPI FHIR R4 objects.
 */
public interface FhirProviderClient {

    /**
     * @return the unique name/identifier of this provider (e.g. "mock", "remote")
     */
    String getProviderName();

    /**
     * Initializes the client with connection configuration.
     */
    void configure(FhirConnectionConfig config);

    /**
     * Search for patients.
     */
    FhirSearchResult<Patient> searchPatients(FhirSearchCriteria criteria);

    /**
     * Retrieve a single patient by ID.
     */
    Optional<Patient> getPatient(String id);

    /**
     * Search for encounters.
     */
    FhirSearchResult<Encounter> searchEncounters(FhirSearchCriteria criteria);

    /**
     * Search for observations (vitals, labs).
     */
    FhirSearchResult<Observation> searchObservations(FhirSearchCriteria criteria);

    /**
     * Search for appointments.
     */
    FhirSearchResult<Appointment> searchAppointments(FhirSearchCriteria criteria);

    /**
     * Search for medications.
     */
    FhirSearchResult<MedicationRequest> searchMedications(FhirSearchCriteria criteria);

    /**
     * Search for conditions (diagnoses).
     */
    FhirSearchResult<Condition> searchConditions(FhirSearchCriteria criteria);

    /**
     * Search for allergy intolerances.
     */
    FhirSearchResult<AllergyIntolerance> searchAllergies(FhirSearchCriteria criteria);
}
