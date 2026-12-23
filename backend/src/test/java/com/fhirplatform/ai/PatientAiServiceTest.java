package com.fhirplatform.ai;

import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PatientAiServiceTest {

    @Mock
    private PatientRepository patientRepository;

    @Mock
    private com.fhirplatform.clinical.ClinicalService clinicalService;

    @Mock
    private PatientContextBuilder contextBuilder;

    @Mock
    private LlmProvider llmProvider;

    @Mock
    private PatientAuthorizationService authorizationService;

    @InjectMocks
    private PatientAiService patientAiService;

    private Patient mockPatient;
    private UUID patientId;

    @BeforeEach
    void setUp() {
        patientId = UUID.randomUUID();
        mockPatient = new Patient("fhir-123", "John", "Doe", LocalDate.of(1980, 1, 1), "male");
    }

    @Test
    void authorizationCheckedBeforeContextRetrieval() {
        doThrow(new AccessDeniedException("Access is denied"))
                .when(authorizationService).checkAccess("unauthorized@modmed.test", patientId);

        assertThatThrownBy(() -> patientAiService.generatePatientSummary(
                patientId, "unauthorized@modmed.test", new com.fhirplatform.ai.dto.AiSummaryRequest()))
                .isInstanceOf(AccessDeniedException.class);

        verify(patientRepository, never()).findById(any());
        verify(clinicalService, never()).getEncounters(any());
        verify(llmProvider, never()).isAvailable();
        verify(llmProvider, never()).generateText(any());
    }

    @Test
    void ollamaFailureIsHandled() {
        doNothing().when(authorizationService).checkAccess("doctor@modmed.test", patientId);
        when(patientRepository.findById(patientId)).thenReturn(Optional.of(mockPatient));
        when(llmProvider.isAvailable()).thenReturn(true);

        PatientContext mockContext = new PatientContext("Prompt Text", java.util.Collections.emptyList());
        when(contextBuilder.buildContext(any(), any(), any(), any(), any())).thenReturn(mockContext);
        when(llmProvider.generateText("Prompt Text")).thenThrow(new LlmProviderException("Service Unavailable"));

        assertThatThrownBy(() -> patientAiService.generatePatientSummary(
                patientId, "doctor@modmed.test", new com.fhirplatform.ai.dto.AiSummaryRequest()))
                .isInstanceOf(LlmProviderException.class);
    }
}
