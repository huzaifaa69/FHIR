package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import com.fhirplatform.ai.dto.SummaryStatement;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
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
        assertThat(response.getStatements().get(0).origin()).isEqualTo(SummaryStatement.ORIGIN_AI);
    }

    @Test
    void combinesCodeGeneratedRecordsFactsIncludingVisitsAndLatestResultsWithMaxOneAiStatement() {
        PatientAiService realContextService = new PatientAiService(
                patientRepository,
                clinicalService,
                authorizationService,
                new PatientContextBuilder(),
                new AiSummaryStatementParser(),
                llmProvider,
                auditLogRepository,
                feedbackRepository,
                "llama3.1:8b"
        );

        Instant ts = Instant.parse("2026-11-12T09:00:00Z");
        doNothing().when(authorizationService).checkAccess("doctor@clinic.test", patientId);
        when(patientRepository.findById(patientId)).thenReturn(Optional.of(mockPatient));
        when(llmProvider.isAvailable()).thenReturn(true);

        when(clinicalService.getAllergies(patientId)).thenReturn(List.of());
        when(clinicalService.getConditions(patientId)).thenReturn(List.of(
                new Condition("c-1", mockPatient, "44054006", "Type 2 diabetes mellitus", "active", "confirmed", ts, ts)
        ));
        when(clinicalService.getMedications(patientId)).thenReturn(List.of(
                new Medication("m-1", mockPatient, "active", "order", "1", "Drug A 5 mg", "OD", ts),
                new Medication("m-2", mockPatient, "active", "order", "2", "Drug B 10 mg", "1-0-1 after food", ts),
                new Medication("m-3", mockPatient, "active", "order", "3", "Drug C 20 mg", "0-0-1 at night", ts),
                new Medication("m-4", mockPatient, "active", "order", "4", "Drug D 50 mg", "SOS", ts),
                new Medication("m-5", mockPatient, "active", "order", "5", "Drug E 100 mg", "1-0-0", ts),
                new Medication("m-6", mockPatient, "active", "order", "6", "Drug F 500 mg", "BD", ts)
        ));
        when(clinicalService.getEncounters(patientId)).thenReturn(List.of(
                new Encounter("e-1", mockPatient, "finished", "AMB", ts, ts)
        ));
        when(clinicalService.getObservations(patientId)).thenReturn(List.of(
                new Observation("o-1", mockPatient, null, "final", "laboratory", "2160-0", "Serum Creatinine", "1.82", "mg/dL", ts)
        ));

        int expectedAge = java.time.Period.between(
                mockPatient.getBirthDate(), java.time.LocalDate.now(java.time.ZoneOffset.UTC)).getYears();
        String rawLlm = "- A " + expectedAge + "-year-old male | with Type 2 diabetes mellitus.\n"
                + "- Second extra statement that must be dropped.";
        when(llmProvider.generate(anyString())).thenReturn(new LlmGenerationResult(rawLlm, 220, 20, 800L, 8192));

        AiSummaryResponse response = realContextService.generatePatientSummary(
                patientId, "doctor@clinic.test", new AiSummaryRequest());

        List<SummaryStatement> recordStmts = response.getStatements().stream()
                .filter(s -> SummaryStatement.ORIGIN_RECORDS.equals(s.origin()))
                .toList();
        List<SummaryStatement> aiStmts = response.getStatements().stream()
                .filter(s -> SummaryStatement.ORIGIN_AI.equals(s.origin()))
                .toList();

        assertThat(recordStmts).hasSize(5);
        assertThat(recordStmts.get(0).text()).isEqualTo("No allergy information recorded");
        assertThat(recordStmts.get(0).verified()).isTrue();
        assertThat(recordStmts.get(2).text()).startsWith("Active medications (6): ");
        assertThat(recordStmts.get(2).text()).contains("Drug A 5 mg OD", "Drug B 10 mg 1-0-1 after food", "Drug F 500 mg BD");
        assertThat(recordStmts.get(2).sources()).hasSize(6);
        assertThat(recordStmts.get(3).text()).isEqualTo("Visits: 1 in total, most recent on 2026-11-12");
        assertThat(recordStmts.get(3).sources()).containsExactly(
                new SourceReference("Encounter", "e-1", "2026-11-12"),
                AiSummaryStatementParser.RECORD_COUNTS_SOURCE
        );
        assertThat(recordStmts.get(4).text()).isEqualTo("Serum Creatinine 1.82 mg/dL on 2026-11-12");
        assertThat(recordStmts.get(4).sources()).extracting(SourceReference::resourceId).containsExactly("o-1");

        // AI overview has at most 1 statement with code-attached Patient + matched Condition sources
        assertThat(aiStmts).hasSize(1);
        assertThat(aiStmts.get(0).verified()).isTrue();
        assertThat(aiStmts.get(0).sources()).containsExactly(
                new SourceReference("Patient", "fhir-123", "1980-01-01"),
                new SourceReference("Condition", "c-1", "2026-11-12")
        );

        // Records statements always precede AI statement and no statement contains "|"
        assertThat(response.getStatements().subList(0, 5)).isEqualTo(recordStmts);
        assertThat(response.getStatements()).allSatisfy(s -> assertThat(s.text()).doesNotContain("|"));
    }
}
