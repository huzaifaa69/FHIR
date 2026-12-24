package com.fhirplatform.patient;

import com.fhirplatform.common.PostgresIntegrationTest;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.observation.ObservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PatientRepositoryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private ObservationRepository observationRepository;

    @Test
    void testSaveAndRetrievePatientInPostgres() {
        Patient patient = new Patient("test-fhir-1", "Integration", "Test", LocalDate.of(1990, 1, 1), "male");
        Patient saved = patientRepository.save(patient);

        assertThat(saved.getId()).isNotNull();

        Optional<Patient> retrieved = patientRepository.findById(saved.getId());
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getFhirId()).isEqualTo("test-fhir-1");
        assertThat(retrieved.get().getFirstName()).isEqualTo("Integration");
    }

    @Test
    void testSaveAndRetrieveLongObservationValueInPostgres() {
        Patient patient = patientRepository.save(
                new Patient("test-fhir-long-obs", "Survey", "Patient", LocalDate.of(1980, 6, 15), "female")
        );
        String longSurveyValue = "Within the last year, have you been afraid of your partner or ex-partner: No; "
                + "Do you feel physically and emotionally safe where you currently live [PRAPARE]: Yes; "
                + "Are you a refugee: No; "
                + "Have you spent more than 2 nights in a row in a jail, prison, detention center, or juvenile correctional facility in past 1 year [PRAPARE]: No";
        assertThat(longSurveyValue.length()).isGreaterThan(255);

        Observation obs = new Observation(
                "pg-long-obs-1", patient, null, "final", "survey", "93025-5",
                "PRAPARE", longSurveyValue, null, Instant.now()
        );
        observationRepository.save(obs);

        Optional<Observation> retrieved = observationRepository.findByFhirId("pg-long-obs-1");
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getValue()).isEqualTo(longSurveyValue);
    }
}
