package com.fhirplatform.fhir.client;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import com.fhirplatform.fhir.model.FhirSearchCriteria;
import com.fhirplatform.fhir.model.FhirSearchResult;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "fhir.provider=modmed",
        "fhir.modmed.base-url=http://localhost:8089/fhir/r4",
        "fhir.modmed.token=test-token"
})
class ModMedFhirProviderAdapterTest {

    private static WireMockServer wireMockServer;

    @Autowired
    private ModMedFhirProviderAdapter modMedAdapter;

    @BeforeAll
    static void setupClass() {
        wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().port(8089));
        wireMockServer.start();
    }

    @AfterAll
    static void teardownClass() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @Test
    void testGetPatientSuccess() {
        // Arrange
        String fhirId = "12345";
        String mockResponse = """
                {
                  "resourceType": "Patient",
                  "id": "12345",
                  "name": [
                    {
                      "family": "Doe",
                      "given": [
                        "John"
                      ]
                    }
                  ]
                }
                """;

        wireMockServer.stubFor(get(urlEqualTo("/fhir/r4/Patient/12345"))
                .withHeader("Authorization", equalTo("Bearer test-token"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(mockResponse)));

        // Act
        Optional<Patient> patientOpt = modMedAdapter.getPatient(fhirId);

        // Assert
        assertTrue(patientOpt.isPresent());
        Patient patient = patientOpt.get();
        assertEquals("12345", patient.getIdElement().getIdPart());
        assertEquals("Doe", patient.getNameFirstRep().getFamily());
    }

    @Test
    void testGetPatientNotFound() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/fhir/r4/Patient/999"))
                .willReturn(aResponse().withStatus(404)));

        // Act
        Optional<Patient> patientOpt = modMedAdapter.getPatient("999");

        // Assert
        assertTrue(patientOpt.isEmpty());
    }
}
