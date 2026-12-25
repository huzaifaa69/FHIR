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
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Mock implementation of FhirProviderClient that returns synthetic FHIR data from JSON files.
 * Loads both the base mock-fhir/*-bundle.json files and any per-patient mock-fhir/opd-patient-*.json bundles.
 */
@Component
public class MockFhirProviderAdapter implements FhirProviderClient {

    private static final Logger log = LoggerFactory.getLogger(MockFhirProviderAdapter.class);
    private static final String OPD_BUNDLE_PATTERN = "classpath*:mock-fhir/opd-patient-*.json";

    private final FhirContext fhirContext;
    private volatile List<Bundle> cachedOpdBundles;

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
        List<Patient> patients = loadAllResources("mock-fhir/patient-bundle.json", Patient.class);
        return new FhirSearchResult<>(patients, patients.size(), null);
    }

    @Override
    public Optional<Patient> getPatient(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return loadAllResources("mock-fhir/patient-bundle.json", Patient.class).stream()
                .filter(p -> p.hasIdElement() && id.equals(p.getIdElement().getIdPart()))
                .findFirst();
    }

    @Override
    public FhirSearchResult<Encounter> searchEncounters(FhirSearchCriteria criteria) {
        List<Encounter> encounters = loadAllResources("mock-fhir/encounter-bundle.json", Encounter.class);
        if (criteria != null && criteria.getPatientId() != null) {
            encounters = encounters.stream()
                    .filter(e -> e.hasSubject() && matchesPatientReference(e.getSubject().getReference(), criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(encounters, encounters.size(), null);
    }

    @Override
    public FhirSearchResult<Observation> searchObservations(FhirSearchCriteria criteria) {
        List<Observation> observations = loadAllResources("mock-fhir/observation-bundle.json", Observation.class);
        if (criteria != null && criteria.getPatientId() != null) {
            observations = observations.stream()
                    .filter(o -> o.hasSubject() && matchesPatientReference(o.getSubject().getReference(), criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(observations, observations.size(), null);
    }

    @Override
    public FhirSearchResult<Appointment> searchAppointments(FhirSearchCriteria criteria) {
        List<Appointment> appointments = loadAllResources("mock-fhir/appointment-bundle.json", Appointment.class);
        if (criteria != null && criteria.getPatientId() != null) {
            appointments = appointments.stream()
                    .filter(a -> a.getParticipant().stream().anyMatch(
                            p -> p.hasActor() && matchesPatientReference(p.getActor().getReference(), criteria.getPatientId())))
                    .toList();
        }
        return new FhirSearchResult<>(appointments, appointments.size(), null);
    }

    @Override
    public FhirSearchResult<MedicationRequest> searchMedications(FhirSearchCriteria criteria) {
        List<MedicationRequest> medications = loadAllResources("mock-fhir/medication-bundle.json", MedicationRequest.class);
        if (criteria != null && criteria.getPatientId() != null) {
            medications = medications.stream()
                    .filter(m -> m.hasSubject() && matchesPatientReference(m.getSubject().getReference(), criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(medications, medications.size(), null);
    }

    @Override
    public FhirSearchResult<Condition> searchConditions(FhirSearchCriteria criteria) {
        List<Condition> conditions = loadAllResources("mock-fhir/condition-bundle.json", Condition.class);
        if (criteria != null && criteria.getPatientId() != null) {
            conditions = conditions.stream()
                    .filter(c -> c.hasSubject() && matchesPatientReference(c.getSubject().getReference(), criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(conditions, conditions.size(), null);
    }

    @Override
    public FhirSearchResult<AllergyIntolerance> searchAllergies(FhirSearchCriteria criteria) {
        List<AllergyIntolerance> allergies = loadAllResources("mock-fhir/allergy-bundle.json", AllergyIntolerance.class);
        if (criteria != null && criteria.getPatientId() != null) {
            allergies = allergies.stream()
                    .filter(a -> a.hasPatient() && matchesPatientReference(a.getPatient().getReference(), criteria.getPatientId()))
                    .toList();
        }
        return new FhirSearchResult<>(allergies, allergies.size(), null);
    }

    private boolean matchesPatientReference(String reference, String patientId) {
        if (reference == null || patientId == null) {
            return false;
        }
        return reference.equals(patientId) || reference.endsWith("/" + patientId);
    }

    private <T extends org.hl7.fhir.r4.model.Resource> List<T> loadAllResources(String baseBundlePath, Class<T> type) {
        List<T> all = new ArrayList<>();
        Bundle baseBundle = loadBundle(baseBundlePath);
        all.addAll(extractResources(baseBundle, type));
        for (Bundle opdBundle : loadOpdBundles()) {
            all.addAll(extractResources(opdBundle, type));
        }
        return List.copyOf(all);
    }

    private List<Bundle> loadOpdBundles() {
        List<Bundle> bundles = cachedOpdBundles;
        if (bundles != null) {
            return bundles;
        }
        synchronized (this) {
            if (cachedOpdBundles != null) {
                return cachedOpdBundles;
            }
            List<Bundle> loaded = new ArrayList<>();
            try {
                PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
                Resource[] resources = resolver.getResources(OPD_BUNDLE_PATTERN);
                Arrays.sort(resources, Comparator.comparing(r -> r.getFilename() != null ? r.getFilename() : ""));
                IParser parser = fhirContext.newJsonParser();
                for (Resource resource : resources) {
                    try (InputStreamReader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
                        loaded.add(parser.parseResource(Bundle.class, reader));
                    } catch (Exception e) {
                        log.error("Failed to load mock OPD FHIR bundle {}", resource.getFilename(), e);
                    }
                }
            } catch (Exception e) {
                log.error("Failed to scan mock OPD FHIR bundles with pattern {}", OPD_BUNDLE_PATTERN, e);
            }
            cachedOpdBundles = List.copyOf(loaded);
            return cachedOpdBundles;
        }
    }

    private Bundle loadBundle(String path) {
        try {
            ClassPathResource resource = new ClassPathResource(path);
            if (!resource.exists()) {
                log.warn("Mock FHIR bundle not found at {}. Returning empty bundle.", path);
                return new Bundle().setType(Bundle.BundleType.SEARCHSET);
            }
            IParser parser = fhirContext.newJsonParser();
            try (InputStreamReader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
                return parser.parseResource(Bundle.class, reader);
            }
        } catch (Exception e) {
            log.error("Failed to load mock FHIR bundle from {}", path, e);
            return new Bundle().setType(Bundle.BundleType.SEARCHSET);
        }
    }

    private <T extends org.hl7.fhir.r4.model.Resource> List<T> extractResources(Bundle bundle, Class<T> type) {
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
