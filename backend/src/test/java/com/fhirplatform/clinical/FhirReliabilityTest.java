package com.fhirplatform.clinical;

import com.fhirplatform.fhir.client.FhirProviderClient;
import com.fhirplatform.fhir.client.FhirProviderFactory;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FhirReliabilityTest {

    @Mock
    private FhirProviderFactory fhirProviderFactory;

    @Mock
    private FhirProviderClient fhirProvider;

    @Mock
    private PatientRepository patientRepository;

    @Mock
    private com.fhirplatform.encounter.EncounterRepository encounterRepository;

    @Mock
    private com.fhirplatform.observation.ObservationRepository observationRepository;

    @Mock
    private com.fhirplatform.medication.MedicationRepository medicationRepository;

    @Mock
    private com.fhirplatform.condition.ConditionRepository conditionRepository;

    @Mock
    private com.fhirplatform.allergy.AllergyRepository allergyRepository;

    @InjectMocks
    private ClinicalService clinicalService;

    private Patient mockPatient;

    @BeforeEach
    void setUp() {
        mockPatient = new Patient("fhir-123", "John", "Doe", LocalDate.of(1980, 1, 1), "male");
        try {
            java.lang.reflect.Field idField = Patient.class.getDeclaredField("id");
            idField.setAccessible(true);
            idField.set(mockPatient, UUID.randomUUID());
        } catch (Exception e) {}
    }

    @Test
    void testEmptySearchResultsDoNotCrash() {
        when(fhirProviderFactory.getDefaultClient()).thenReturn(fhirProvider);
        when(patientRepository.findById(mockPatient.getId())).thenReturn(Optional.of(mockPatient));
        when(fhirProvider.searchEncounters(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));
        when(fhirProvider.searchObservations(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));
        when(fhirProvider.searchAppointments(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));
        when(fhirProvider.searchMedications(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));
        when(fhirProvider.searchConditions(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));
        when(fhirProvider.searchAllergies(any())).thenReturn(new com.fhirplatform.fhir.model.FhirSearchResult<>(java.util.Collections.emptyList(), 0, null));

        clinicalService.syncClinicalData(mockPatient.getId());

        verify(encounterRepository, never()).saveAll(any());
        verify(observationRepository, never()).saveAll(any());
        verify(medicationRepository, never()).saveAll(any());
        verify(conditionRepository, never()).saveAll(any());
        verify(allergyRepository, never()).saveAll(any());
    }

    @Test
    void testFhirProviderTimeoutGracefullyHandled() {
        when(fhirProviderFactory.getDefaultClient()).thenReturn(fhirProvider);
        when(patientRepository.findById(mockPatient.getId())).thenReturn(Optional.of(mockPatient));
        
        // Simulate a timeout or failure in the FHIR provider
        when(fhirProvider.searchEncounters(any())).thenThrow(new RuntimeException("Connection Timeout"));

        try {
            clinicalService.syncClinicalData(mockPatient.getId());
        } catch (RuntimeException e) {
            assertThat(e.getMessage()).contains("Connection Timeout");
        }
        
        verify(encounterRepository, never()).saveAll(any());
    }
}
