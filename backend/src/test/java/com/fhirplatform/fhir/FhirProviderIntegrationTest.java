package com.fhirplatform.fhir;

import com.fhirplatform.fhir.client.FhirProviderClient;
import com.fhirplatform.fhir.client.FhirProviderFactory;
import com.fhirplatform.fhir.mapper.PatientMapper;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class FhirProviderIntegrationTest {

    @Autowired
    private FhirProviderFactory fhirProviderFactory;

    @Autowired
    private PatientMapper patientMapper;

    @Test
    void testMockFhirProviderAndMapper() {
        FhirProviderClient client = fhirProviderFactory.getDefaultClient();
        assertThat(client.getProviderName()).isEqualTo("mock");

        FhirSearchCriteria criteria = new FhirSearchCriteria();
        FhirSearchResult<Patient> result = client.searchPatients(criteria);

        assertThat(result.total()).isGreaterThan(0);
        assertThat(result.resources()).isNotEmpty();

        Patient fhirPatient = result.resources().get(0);
        assertThat(fhirPatient.getIdElement().getIdPart()).isEqualTo("mock-patient-1");

        com.fhirplatform.patient.Patient internalPatient = patientMapper.mapToInternal(fhirPatient);
        assertThat(internalPatient).isNotNull();
        assertThat(internalPatient.getFhirId()).isEqualTo("mock-patient-1");
        assertThat(internalPatient.getFirstName()).isEqualTo("John");
        assertThat(internalPatient.getLastName()).isEqualTo("Smith");
    }
}
