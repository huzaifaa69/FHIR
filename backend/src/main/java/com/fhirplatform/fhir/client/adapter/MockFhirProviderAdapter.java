package com.fhirplatform.fhir.client.adapter;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.IParser;
import com.fhirplatform.fhir.client.FhirProviderClient;
import com.fhirplatform.fhir.model.FhirConnectionConfig;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.hl7.fhir.r4.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Mock implementation of FhirProviderClient that returns synthetic FHIR data from JSON files.
 */
@Component
public class MockFhirProviderAdapter implements FhirProviderClient {

    private static final Logger log = LoggerFactory.getLogger(MockFhirProviderAdapter.class);
    private final FhirContext fhirContext;

    public MockFhirProviderAdapter(FhirContext fhirContext) {
        this.fhirContext = fhirContext;
    }

    @Override
    public String getProviderName() {
        return "mock";
    }

    @Override
    public void configure(FhirConnectionConfig config) {
        log.info("Mock FHIR provider configured with config: {}", config);
    }

    @Override
    public FhirSearchResult<Patient> searchPatients(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/patient-bundle.json");
        List<Patient> patients = extractResources(bundle, Patient.class);
        return new FhirSearchResult<>(patients, patients.size(), null);
    }

    @Override
    public Optional<Patient> getPatient(String id) {
        Bundle bundle = loadBundle("mock-fhir/patient-bundle.json");
        return extractResources(bundle, Patient.class).stream()
                .filter(p -> p.getIdElement().getIdPart().equals(id))
                .findFirst();
    }

    @Override
    public FhirSearchResult<Encounter> searchEncounters(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/encounter-bundle.json");
        List<Encounter> encounters = extractResources(bundle, Encounter.class);
        if (criteria.getPatientId() != null) {
            encounters = encounters.stream()
                    .filter(e -> e.hasSubject() && e.getSubject().getReference().endsWith(criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(encounters, encounters.size(), null);
    }

    @Override
    public FhirSearchResult<Observation> searchObservations(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/observation-bundle.json");
        List<Observation> observations = extractResources(bundle, Observation.class);
        if (criteria.getPatientId() != null) {
            observations = observations.stream()
                    .filter(o -> o.hasSubject() && o.getSubject().getReference().endsWith(criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(observations, observations.size(), null);
    }

    @Override
    public FhirSearchResult<Appointment> searchAppointments(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/appointment-bundle.json");
        List<Appointment> appointments = extractResources(bundle, Appointment.class);
        if (criteria.getPatientId() != null) {
            appointments = appointments.stream()
                    .filter(a -> a.getParticipant().stream().anyMatch(p -> p.hasActor() && p.getActor().getReference().endsWith(criteria.getPatientId())))
                    .toList();
        }
        return new FhirSearchResult<>(appointments, appointments.size(), null);
    }

    @Override
    public FhirSearchResult<MedicationRequest> searchMedications(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/medication-bundle.json");
        List<MedicationRequest> medications = extractResources(bundle, MedicationRequest.class);
        if (criteria.getPatientId() != null) {
            medications = medications.stream()
                    .filter(m -> m.hasSubject() && m.getSubject().getReference().endsWith(criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(medications, medications.size(), null);
    }

    @Override
    public FhirSearchResult<Condition> searchConditions(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/condition-bundle.json");
        List<Condition> conditions = extractResources(bundle, Condition.class);
        if (criteria.getPatientId() != null) {
            conditions = conditions.stream()
                    .filter(c -> c.hasSubject() && c.getSubject().getReference().endsWith(criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(conditions, conditions.size(), null);
    }

    @Override
    public FhirSearchResult<AllergyIntolerance> searchAllergies(FhirSearchCriteria criteria) {
        Bundle bundle = loadBundle("mock-fhir/allergy-bundle.json");
        List<AllergyIntolerance> allergies = extractResources(bundle, AllergyIntolerance.class);
        if (criteria.getPatientId() != null) {
            allergies = allergies.stream()
                    .filter(a -> a.hasPatient() && a.getPatient().getReference().endsWith(criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(allergies, allergies.size(), null);
    }

    private Bundle loadBundle(String path) {
        try {
            ClassPathResource resource = new ClassPathResource(path);
            if (!resource.exists()) {
                log.warn("Mock FHIR bundle not found at {}. Returning empty bundle.", path);
                return new Bundle().setType(Bundle.BundleType.SEARCHSET);
            }
            IParser parser = fhirContext.newJsonParser();
            return parser.parseResource(Bundle.class, new InputStreamReader(resource.getInputStream()));
        } catch (Exception e) {
            log.error("Failed to load mock FHIR bundle from {}", path, e);
            return new Bundle().setType(Bundle.BundleType.SEARCHSET);
        }
    }

    private <T extends Resource> List<T> extractResources(Bundle bundle, Class<T> type) {
        if (bundle == null || bundle.getEntry() == null) {
            return Collections.emptyList();
        }
        return bundle.getEntry().stream()
                .map(Bundle.BundleEntryComponent::getResource)
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }
}
