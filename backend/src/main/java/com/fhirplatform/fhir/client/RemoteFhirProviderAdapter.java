package com.fhirplatform.fhir.client;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Adapter for connecting to any standard HL7 FHIR R4 server (e.g., local HAPI FHIR or a remote EHR).
 * Activated when {@code fhir.provider=remote} is configured.
 */
@Component
@ConditionalOnProperty(name = "fhir.provider", havingValue = "remote")
public class RemoteFhirProviderAdapter implements FhirProviderClient {

    private static final Logger log = LoggerFactory.getLogger(RemoteFhirProviderAdapter.class);
    private static final int DEFAULT_PAGE_SIZE = 200;
    private static final int MAX_PAGES = 100;

    private final IGenericClient fhirClient;

    public RemoteFhirProviderAdapter(IGenericClient fhirClient) {
        this.fhirClient = fhirClient;
    }

    @Override
    public void configure(com.fhirplatform.fhir.model.FhirConnectionConfig config) {
        // Configuration is injected via RemoteFhirConfig properties.
    }

    @Override
    public String getProviderName() {
        return "remote";
    }

    @Override
    public Optional<Patient> getPatient(String id) {
        log.debug("Fetching remote FHIR patient with id: {}", id);
        try {
            Patient patient = fhirClient.read()
                    .resource(Patient.class)
                    .withId(id)
                    .execute();
            return Optional.ofNullable(patient);
        } catch (Exception e) {
            log.warn("Error fetching remote FHIR patient {}: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public FhirSearchResult<Patient> searchPatients(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(Patient.class)
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<Patient> patients = collectAllPages(bundle, Patient.class);
        return new FhirSearchResult<>(patients, patients.size(), null);
    }

    @Override
    public FhirSearchResult<Observation> searchObservations(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(Observation.class)
                .where(Observation.SUBJECT.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<Observation> obs = collectAllPages(bundle, Observation.class);
        return new FhirSearchResult<>(obs, obs.size(), null);
    }

    @Override
    public FhirSearchResult<Encounter> searchEncounters(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(Encounter.class)
                .where(Encounter.SUBJECT.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<Encounter> encounters = collectAllPages(bundle, Encounter.class);
        return new FhirSearchResult<>(encounters, encounters.size(), null);
    }

    @Override
    public FhirSearchResult<Appointment> searchAppointments(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(Appointment.class)
                .where(Appointment.ACTOR.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<Appointment> appointments = collectAllPages(bundle, Appointment.class);
        return new FhirSearchResult<>(appointments, appointments.size(), null);
    }

    @Override
    public FhirSearchResult<MedicationRequest> searchMedications(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(MedicationRequest.class)
                .where(MedicationRequest.SUBJECT.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<MedicationRequest> meds = collectAllPages(bundle, MedicationRequest.class);
        return new FhirSearchResult<>(meds, meds.size(), null);
    }

    @Override
    public FhirSearchResult<Condition> searchConditions(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(Condition.class)
                .where(Condition.SUBJECT.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<Condition> conditions = collectAllPages(bundle, Condition.class);
        return new FhirSearchResult<>(conditions, conditions.size(), null);
    }

    @Override
    public FhirSearchResult<AllergyIntolerance> searchAllergies(FhirSearchCriteria criteria) {
        int pageSize = resolvePageSize(criteria);
        Bundle bundle = fhirClient.search()
                .forResource(AllergyIntolerance.class)
                .where(AllergyIntolerance.PATIENT.hasId(criteria.getPatientId()))
                .count(pageSize)
                .returnBundle(Bundle.class)
                .execute();

        List<AllergyIntolerance> allergies = collectAllPages(bundle, AllergyIntolerance.class);
        return new FhirSearchResult<>(allergies, allergies.size(), null);
    }

    private int resolvePageSize(FhirSearchCriteria criteria) {
        if (criteria != null && criteria.getCount() != null && criteria.getCount() > 0) {
            return criteria.getCount();
        }
        return DEFAULT_PAGE_SIZE;
    }

    private <T extends IBaseResource> List<T> collectAllPages(Bundle firstPage, Class<T> resourceType) {
        List<T> results = new ArrayList<>();
        Bundle current = firstPage;
        int pages = 0;

        while (current != null && pages < MAX_PAGES) {
            pages++;
            for (Bundle.BundleEntryComponent entry : current.getEntry()) {
                if (entry.hasResource() && resourceType.isInstance(entry.getResource())) {
                    results.add(resourceType.cast(entry.getResource()));
                }
            }
            if (current.getLink(Bundle.LINK_NEXT) != null) {
                current = fhirClient.loadPage().next(current).execute();
            } else {
                break;
            }
        }
        return results;
    }
}
