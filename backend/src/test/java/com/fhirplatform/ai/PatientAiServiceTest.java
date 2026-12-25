package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Mock
    private AiAuditLogRepository auditLogRepository;

    @Mock
    private AiSummaryFeedbackRepository feedbackRepository;

    private PatientAiService patientAiService;

    private Patient mockPatient;
    private UUID patientId;

    @BeforeEach
    void setUp() {
        patientAiService = new PatientAiService(
                patientRepository,
                clinicalService,
                authorizationService,
                contextBuilder,
                new AiSummaryStatementParser(),
                llmProvider,
                auditLogRepository,
                feedbackRepository,
                "llama3.1:8b"
        );
        patientId = UUID.randomUUID();
        mockPatient = new Patient("fhir-123", "John", "Doe", LocalDate.of(1980, 1, 1), "male");
    }

    @Test
    void authorizationCheckedBeforeContextRetrieval() {
        doThrow(new AccessDeniedException("Access is denied"))
                .when(authorizationService).checkAccess("unauthorized@clinic.test", patientId);

        assertThatThrownBy(() -> patientAiService.generatePatientSummary(
                patientId, "unauthorized@clinic.test", new AiSummaryRequest()))
                .isInstanceOf(AccessDeniedException.class);

        verify(patientRepository, never()).findById(any());
        verify(clinicalService, never()).getEncounters(any());
        verify(clinicalService, never()).getConditions(any());
        verify(clinicalService, never()).getAllergies(any());
        verify(llmProvider, never()).isAvailable();
        verify(llmProvider, never()).generateText(any());
    }

    @Test
    void ollamaFailureIsHandled() {
        doNothing().when(authorizationService).checkAccess("doctor@clinic.test", patientId);
        when(patientRepository.findById(patientId)).thenReturn(Optional.of(mockPatient));
        when(llmProvider.isAvailable()).thenReturn(true);

        PatientContext mockContext = new PatientContext("Prompt Text", java.util.Collections.emptyList());
        when(contextBuilder.buildContext(any(), any(), any(), any(), any(), any(), any())).thenReturn(mockContext);
        when(llmProvider.generateText("Prompt Text")).thenThrow(new LlmProviderException("Service Unavailable"));

        assertThatThrownBy(() -> patientAiService.generatePatientSummary(
                patientId, "doctor@clinic.test", new AiSummaryRequest()))
                .isInstanceOf(LlmProviderException.class);
    }

    @Test
    void parsesCitedStatementsAndIncludesDisclaimer() {
        doNothing().when(authorizationService).checkAccess("doctor@clinic.test", patientId);
        when(patientRepository.findById(patientId)).thenReturn(Optional.of(mockPatient));
        when(llmProvider.isAvailable()).thenReturn(true);

        SourceReference obsRef = new SourceReference("Observation", "obs-1", "2024-05-01");
        PatientContext mockContext = new PatientContext("Prompt Text", List.of(obsRef));
        when(contextBuilder.buildContext(any(), any(), any(), any(), any(), any(), any())).thenReturn(mockContext);
        when(llmProvider.generateText("Prompt Text"))
                .thenReturn("- Blood pressure was 120 mmHg [Observation/obs-1 | 2024-05-01].");

        AiSummaryResponse response = patientAiService.generatePatientSummary(
                patientId, "doctor@clinic.test", new AiSummaryRequest());

        verify(clinicalService).getConditions(patientId);
        verify(clinicalService).getAllergies(patientId);
        assertThat(response.getDisclaimer()).isEqualTo("AI-generated summary. Verify against the source records.");
        assertThat(response.getStatements()).hasSize(1);
        assertThat(response.getStatements().get(0).text()).isEqualTo("Blood pressure was 120 mmHg.");
        assertThat(response.getStatements().get(0).sources()).containsExactly(obsRef);
    }
}
