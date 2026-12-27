package com.fhirplatform.ai;

import com.fhirplatform.ai.dto.*;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.clinical.ClinicalService;
import com.fhirplatform.common.exception.BadRequestException;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientConsentService;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class PatientAiService {

    private final PatientRepository patientRepository;
    private final ClinicalService clinicalService;
    private final PatientAuthorizationService authorizationService;
    private final PatientConsentService consentService;
    private final PatientContextBuilder contextBuilder;
    private final AiSummaryStatementParser statementParser;
    private final LlmProvider llmProvider;
    private final AiAuditLogRepository auditLogRepository;
    private final AiSummaryFeedbackRepository feedbackRepository;
    private final String model;

    @Autowired
    public PatientAiService(
            PatientRepository patientRepository,
            ClinicalService clinicalService,
            PatientAuthorizationService authorizationService,
            PatientConsentService consentService,
            PatientContextBuilder contextBuilder,
            AiSummaryStatementParser statementParser,
            LlmProvider llmProvider,
            AiAuditLogRepository auditLogRepository,
            AiSummaryFeedbackRepository feedbackRepository,
            @Value("${ollama.model:llama3.1:8b}") String model) {
        this.patientRepository = patientRepository;
        this.clinicalService = clinicalService;
        this.authorizationService = authorizationService;
        this.consentService = consentService;
        this.contextBuilder = contextBuilder;
        this.statementParser = statementParser;
        this.llmProvider = llmProvider;
        this.auditLogRepository = auditLogRepository;
        this.feedbackRepository = feedbackRepository;
        this.model = model;
    }

    public PatientAiService(
            PatientRepository patientRepository,
            ClinicalService clinicalService,
            PatientAuthorizationService authorizationService,
            PatientContextBuilder contextBuilder,
            AiSummaryStatementParser statementParser,
            LlmProvider llmProvider,
            AiAuditLogRepository auditLogRepository,
            AiSummaryFeedbackRepository feedbackRepository,
            String model) {
        this(patientRepository, clinicalService, authorizationService, null, contextBuilder,
                statementParser, llmProvider, auditLogRepository, feedbackRepository, model);
    }

    @Transactional(readOnly = true)
    public AiSummaryResponse generatePatientSummary(UUID patientId, String username, AiSummaryRequest request) {
        // 1. Authorize access BEFORE reading any patient record or checking LLM availability
        authorizationService.checkAccess(username, patientId);

        // 1b. Enforce pilot consent requirement before reading records or calling LLM
        if (consentService != null) {
            consentService.enforceConsentIfRequired(username, patientId, "AI_SUMMARY");
        }

        // 2. Fetch Patient
        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));

        // 3. Verify LLM availability
        if (!llmProvider.isAvailable()) {
            throw new LlmProviderException("AI service is currently unavailable.");
        }

        // 4. Retrieve Clinical Data
        List<Observation> observations = clinicalService.getObservations(patientId);
        List<Encounter> encounters = clinicalService.getEncounters(patientId);
        List<Medication> medications = clinicalService.getMedications(patientId);
        List<Condition> conditions = clinicalService.getConditions(patientId);
        List<Allergy> allergies = clinicalService.getAllergies(patientId);

        // 5. Build Context (Bounded Data with record type + id + date citation tags)
        String userQuestion = request != null ? request.getQuestion() : null;
        PatientContext context = contextBuilder.buildContext(
                patient, observations, encounters, medications, conditions, allergies, userQuestion);

        // 6. Generate Text (and capture token/latency metadata when available)
        LlmGenerationResult generation = llmProvider.generate(context.promptText());
        String llmResponse = generation != null ? generation.text() : llmProvider.generateText(context.promptText());

        // 7. Combine deterministic code-generated facts ("records") with parsed AI overview or Q&A answer ("ai")
        List<SummaryStatement> recordStatements = context.recordFacts() != null ? context.recordFacts() : List.of();
        List<SummaryStatement> aiStatements = context.isOverviewMode()
                ? statementParser.parseOverview(llmResponse, context.overviewMetadata())
                : statementParser.parse(llmResponse, context.sourceReferences(), AiSummaryStatementParser.DEFAULT_MAX_QUESTION_STATEMENTS);
        List<SummaryStatement> statements = new ArrayList<>(recordStatements.size() + aiStatements.size());
        statements.addAll(recordStatements);
        statements.addAll(aiStatements);

        String summaryText = (aiStatements.size() == 1 && AiSummaryStatementParser.NOT_IN_RECORD.equals(aiStatements.get(0).text()))
                ? AiSummaryStatementParser.NOT_IN_RECORD
                : (llmResponse != null ? llmResponse.trim() : AiSummaryStatementParser.NOT_IN_RECORD);

        AiSummaryResponse response = new AiSummaryResponse(
                null,
                patientId,
                summaryText,
                List.copyOf(statements),
                context.sourceReferences(),
                "Ollama (" + model + ")",
                true,
                AiSummaryResponse.STANDARD_DISCLAIMER,
                Instant.now()
        );
        response.setGenerationMetrics(generation);
        return response;
    }

    @Transactional(readOnly = true)
    public AiAuditLogResponse getAuditLogMetadata(UUID patientId, String username, UUID auditLogId) {
        authorizationService.checkAccess(username, patientId);

        AiAuditLog logEntry = auditLogRepository.findById(auditLogId)
                .orElseThrow(() -> new ResourceNotFoundException("Audit record not found"));
        if (!patientId.equals(logEntry.getPatientId())) {
            throw new ResourceNotFoundException("Audit record not found");
        }
        return AiAuditLogResponse.fromEntity(logEntry);
    }

    @Transactional
    public AiSummaryFeedbackResponse recordFeedback(UUID patientId, String username, AiSummaryFeedbackRequest request) {
        authorizationService.checkAccess(username, patientId);

        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));

        if (request.auditLogId() == null) {
            throw new BadRequestException("Audit log ID is required");
        }

        AiAuditLog logEntry = auditLogRepository.findById(request.auditLogId())
                .orElseThrow(() -> new BadRequestException("Referenced summary audit record not found"));
        if (!patientId.equals(logEntry.getPatientId())) {
            throw new BadRequestException("Referenced summary audit record does not match patient");
        }

        AiSummaryFeedback saved = feedbackRepository.save(
                new AiSummaryFeedback(request.auditLogId(), patient, username, Boolean.TRUE.equals(request.accurate()))
        );
        return AiSummaryFeedbackResponse.fromEntity(saved);
    }
}
