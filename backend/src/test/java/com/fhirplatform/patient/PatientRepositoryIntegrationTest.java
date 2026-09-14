package com.fhirplatform.patient;

import com.fhirplatform.common.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PatientRepositoryIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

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
}
