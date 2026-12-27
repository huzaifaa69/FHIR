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
import java.util.Optional;
import java.util.UUID;

@Service
public class PatientAiService {

    public static final String GENERATED_BY_SNAPSHOT = "Records snapshot";
    public static final String GENERATED_BY_ROUTED = "Records lookup (code-routed)";

    private final PatientRepository patientRepository;
    private final ClinicalService clinicalService;
    private final PatientAuthorizationService authorizationService;
    private final PatientConsentService consentService;
    private final PatientContextBuilder contextBuilder;
    private final AiSummaryStatementParser statementParser;
    private final ClinicalQuestionRouter questionRouter;
    private final LlmProvider llmProvider;
    private final AiAuditLogRepository auditLogRepository;
    private final AiSummaryFeedbackRepository feedbackRepository;
    private final String model;
    private final boolean defaultOverviewEnabled;

    @Autowired
    public PatientAiService(
            PatientRepository patientRepository,
            ClinicalService clinicalService,
            PatientAuthorizationService authorizationService,
            PatientConsentService consentService,
            PatientContextBuilder contextBuilder,
            AiSummaryStatementParser statementParser,
            ClinicalQuestionRouter questionRouter,
            LlmProvider llmProvider,
            AiAuditLogRepository auditLogRepository,
            AiSummaryFeedbackRepository feedbackRepository,
            @Value("${ollama.model:llama3.1:8b}") String model,
            @Value("${ai.default-overview.enabled:false}") boolean defaultOverviewEnabled) {
        this.patientRepository = patientRepository;
        this.clinicalService = clinicalService;
        this.authorizationService = authorizationService;
        this.consentService = consentService;
        this.contextBuilder = contextBuilder;
        this.statementParser = statementParser;
        this.questionRouter = questionRouter != null ? questionRouter : new ClinicalQuestionRouter();
        this.llmProvider = llmProvider;
        this.auditLogRepository = auditLogRepository;
        this.feedbackRepository = feedbackRepository;
        this.model = model;
        this.defaultOverviewEnabled = defaultOverviewEnabled;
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
                statementParser, new ClinicalQuestionRouter(), llmProvider, auditLogRepository,
                feedbackRepository, model, false);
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
            String model,
            boolean defaultOverviewEnabled) {
        this(patientRepository, clinicalService, authorizationService, null, contextBuilder,
                statementParser, new ClinicalQuestionRouter(), llmProvider, auditLogRepository,
                feedbackRepository, model, defaultOverviewEnabled);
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

        // 3. Retrieve Clinical Data
        List<Observation> observations = clinicalService.getObservations(patientId);
        List<Encounter> encounters = clinicalService.getEncounters(patientId);
        List<Medication> medications = clinicalService.getMedications(patientId);
        List<Condition> conditions = clinicalService.getConditions(patientId);
        List<Allergy> allergies = clinicalService.getAllergies(patientId);

        // 4. Build Context (code-generated snapshot facts + bounded prompt / targeted test retrieval)
        String userQuestion = request != null ? request.getQuestion() : null;
        boolean hasQuestion = userQuestion != null && !userQuestion.isBlank();
        PatientContext context = contextBuilder.buildContext(
                patient, observations, encounters, medications, conditions, allergies, userQuestion);
        List<SummaryStatement> recordStatements = context.recordFacts() != null ? context.recordFacts() : List.of();

        // 5a. Default snapshot without LLM when ai.default-overview.enabled=false (default)
        if (!hasQuestion && !defaultOverviewEnabled) {
            String summaryText = recordStatements.isEmpty()
                    ? AiSummaryStatementParser.NOT_IN_RECORD
                    : recordStatements.get(0).text();
            return new AiSummaryResponse(
                    null,
                    patientId,
                    summaryText,
                    List.copyOf(recordStatements),
                    context.sourceReferences(),
                    GENERATED_BY_SNAPSHOT,
                    true,
                    AiSummaryResponse.STANDARD_DISCLAIMER,
                    Instant.now()
            );
        }

        // 5b. Deterministic code-routed clinical question answering BEFORE any LLM call
        if (hasQuestion) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> routedOpt = questionRouter.tryRoute(
                    userQuestion, allergies, conditions, medications, encounters, observations);
            if (routedOpt.isPresent()) {
                ClinicalQuestionRouter.RoutedAnswer routed = routedOpt.get();
                List<SummaryStatement> statements = new ArrayList<>(recordStatements.size() + routed.statements().size());
                statements.addAll(recordStatements);
                statements.addAll(routed.statements());
                return new AiSummaryResponse(
                        null,
                        patientId,
                        routed.summaryText(),
                        List.copyOf(statements),
                        context.sourceReferences(),
                        GENERATED_BY_ROUTED,
                        true,
                        AiSummaryResponse.STANDARD_DISCLAIMER,
                        Instant.now()
                );
            }
        }

        // 6. Verify LLM availability only when an LLM call is actually required
        if (!llmProvider.isAvailable()) {
            throw new LlmProviderException("AI service is currently unavailable.");
        }

        // 7. Generate Text (and capture token/latency metadata when available)
        LlmGenerationResult generation = llmProvider.generate(context.promptText());
        String llmResponse = generation != null ? generation.text() : llmProvider.generateText(context.promptText());

        // 8. Combine deterministic code-generated snapshot facts ("records") with parsed LLM answer ("ai")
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
