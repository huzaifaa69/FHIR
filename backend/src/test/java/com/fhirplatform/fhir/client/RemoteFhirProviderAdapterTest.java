package com.fhirplatform.fhir.client;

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
        "fhir.provider=remote",
        "fhir.remote.base-url=http://localhost:8089/fhir/r4",
        "fhir.remote.token=test-token"
})
class RemoteFhirProviderAdapterTest {

    private static WireMockServer wireMockServer;

    @Autowired
    private RemoteFhirProviderAdapter remoteAdapter;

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

        Optional<Patient> patientOpt = remoteAdapter.getPatient(fhirId);

        assertTrue(patientOpt.isPresent());
        Patient patient = patientOpt.get();
        assertEquals("12345", patient.getIdElement().getIdPart());
        assertEquals("Doe", patient.getNameFirstRep().getFamily());
    }

    @Test
    void testGetPatientNotFound() {
        wireMockServer.stubFor(get(urlEqualTo("/fhir/r4/Patient/999"))
                .willReturn(aResponse().withStatus(404)));

        Optional<Patient> patientOpt = remoteAdapter.getPatient("999");

        assertTrue(patientOpt.isEmpty());
    }

    @Test
    void testSearchPatientsFollowsNextPageWithDefaultPageSize() {
        String page1 = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "link": [
                    { "relation": "next", "url": "http://localhost:8089/fhir/r4/Patient?_page=2" }
                  ],
                  "entry": [
                    { "resource": { "resourceType": "Patient", "id": "p-1", "name": [{ "family": "Alpha" }] } }
                  ]
                }
                """;
        String page2 = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    { "resource": { "resourceType": "Patient", "id": "p-2", "name": [{ "family": "Beta" }] } }
                  ]
                }
                """;

        wireMockServer.stubFor(get(urlPathEqualTo("/fhir/r4/Patient"))
                .withQueryParam("_count", equalTo("200"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(page1)));

        wireMockServer.stubFor(get(urlEqualTo("/fhir/r4/Patient?_page=2"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(page2)));

        FhirSearchCriteria criteria = new FhirSearchCriteria(); // count intentionally null
        FhirSearchResult<Patient> result = remoteAdapter.searchPatients(criteria);

        assertEquals(2, result.total());
        assertEquals("p-1", result.resources().get(0).getIdElement().getIdPart());
        assertEquals("p-2", result.resources().get(1).getIdElement().getIdPart());
    }
}
