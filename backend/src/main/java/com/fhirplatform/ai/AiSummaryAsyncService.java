package com.fhirplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhirplatform.ai.dto.AiPrewarmRequest;
import com.fhirplatform.ai.dto.AiPrewarmResponse;
import com.fhirplatform.ai.dto.AiSummaryRequest;
import com.fhirplatform.ai.dto.AiSummaryResponse;
import com.fhirplatform.ai.dto.AiSummaryStatusResponse;
import com.fhirplatform.ai.dto.SummaryStatement;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.clinical.ClinicalService;
import com.fhirplatform.common.exception.ResourceNotFoundException;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.patient.Patient;
import com.fhirplatform.patient.PatientConsentService;
import com.fhirplatform.patient.PatientRepository;
import com.fhirplatform.security.PatientAuthorizationService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates asynchronous, single-worker AI summary generation backed by {@link AiSummaryCache}.
 * Preserves authorization-before-data-access, metadata-only audit logging, and deterministic citation parsing.
 */
@Service
public class AiSummaryAsyncService {

    private static final Logger log = LoggerFactory.getLogger(AiSummaryAsyncService.class);

    private final PatientRepository patientRepository;
    private final ClinicalService clinicalService;
    private final PatientAuthorizationService authorizationService;
    private final PatientConsentService consentService;
    private final PatientContextBuilder contextBuilder;
    private final AiSummaryStatementParser statementParser;
    private final ClinicalQuestionRouter questionRouter;
    private final LlmProvider llmProvider;
    private final AiAuditService aiAuditService;
    private final AiSummaryCacheRepository cacheRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readTx;
    private final String model;
    private final boolean defaultOverviewEnabled;

    private final ExecutorService workerExecutor;
    private final ConcurrentHashMap<JobKey, JobState> jobs = new ConcurrentHashMap<>();

    public record StartOutcome(boolean cacheHit, AiSummaryStatusResponse response) {}

    private record JobKey(UUID patientId, String questionKey) {}

    private record ContextSnapshot(
            Patient patient,
            PatientContext context,
            String recordsHash,
            String userQuestion,
            ClinicalQuestionRouter.RoutedAnswer routedAnswer,
            boolean requiresLlm
    ) {}

    private static final class JobState {
        final String status; // "pending", "ready", "failed"
        final String recordsHash;
        final Instant startedAt;
        final AiSummaryResponse summary;
        final String error;
        final AtomicBoolean servedReady = new AtomicBoolean(false);

        JobState(String status, String recordsHash, Instant startedAt, AiSummaryResponse summary, String error) {
            this.status = status;
            this.recordsHash = recordsHash;
            this.startedAt = startedAt;
            this.summary = summary;
            this.error = error;
        }

        static JobState pending(String recordsHash, Instant startedAt) {
            return new JobState("pending", recordsHash, startedAt, null, null);
        }

        static JobState ready(String recordsHash, Instant startedAt, AiSummaryResponse summary) {
            return new JobState("ready", recordsHash, startedAt, summary, null);
        }

        static JobState failed(String recordsHash, Instant startedAt, String error) {
            return new JobState("failed", recordsHash, startedAt, null, error);
        }
    }

    public AiSummaryAsyncService(
            PatientRepository patientRepository,
            ClinicalService clinicalService,
            PatientAuthorizationService authorizationService,
            PatientConsentService consentService,
            PatientContextBuilder contextBuilder,
            AiSummaryStatementParser statementParser,
            ClinicalQuestionRouter questionRouter,
            LlmProvider llmProvider,
            AiAuditService aiAuditService,
            AiSummaryCacheRepository cacheRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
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
        this.aiAuditService = aiAuditService;
        this.cacheRepository = cacheRepository;
        this.objectMapper = objectMapper;
        this.model = model;
        this.defaultOverviewEnabled = defaultOverviewEnabled;

        this.writeTx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);

        this.workerExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ai-summary-worker");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void shutdown() {
        workerExecutor.shutdownNow();
    }

    public StartOutcome startSummary(UUID patientId, String username, AiSummaryRequest request) {
        // 1. Authorize access BEFORE reading patient records, checking cache, or queueing jobs
        authorizationService.checkAccess(username, patientId);
        // 1b. Enforce pilot consent requirement before reading records or queueing AI work
        consentService.enforceConsentIfRequired(username, patientId, "AI_SUMMARY");

        String userQuestion = request != null ? request.getQuestion() : null;
        boolean hasQuestion = userQuestion != null && !userQuestion.isBlank();
        boolean regenerate = request != null && request.isRegenerate();
        JobKey jobKey = new JobKey(patientId, normalizeQuestionKey(userQuestion));

        ContextSnapshot snapshot = loadContextSnapshot(patientId, userQuestion);

        // Fast deterministic path (no LLM call): default code-generated snapshot OR code-routed clinical question
        if (!snapshot.requiresLlm()) {
            if (!hasQuestion) {
                if (regenerate) {
                    clearCacheForPatient(patientId);
                    jobs.remove(jobKey);
                } else {
                    Optional<AiSummaryResponse> cachedOpt = findValidCachedSummary(patientId, snapshot.recordsHash());
                    if (cachedOpt.isPresent()) {
                        AiSummaryResponse cached = cachedOpt.get();
                        cached.setCached(true);
                        aiAuditService.logAiAction(
                                username, patientId, "GENERATE_SUMMARY_CACHED", PatientAiService.GENERATED_BY_SNAPSHOT,
                                true, null, cached.getSources());
                        return new StartOutcome(true, AiSummaryStatusResponse.ready(cached, true));
                    }
                }
                AiSummaryResponse immediate = buildAndPersistDeterministicResponse(patientId, username, snapshot, true);
                return new StartOutcome(true, AiSummaryStatusResponse.ready(immediate, false));
            } else {
                // Code-routed question: answer immediately without clobbering the patient's default snapshot cache
                AiSummaryResponse routedResponse = buildAndPersistDeterministicResponse(patientId, username, snapshot, false);
                return new StartOutcome(true, AiSummaryStatusResponse.ready(routedResponse, false));
            }
        }

        if (regenerate) {
            if (!hasQuestion) {
                clearCacheForPatient(patientId);
            }
            jobs.compute(jobKey, (k, existing) ->
                    (existing != null && "pending".equals(existing.status)) ? existing : null);
        } else {
            Optional<AiSummaryResponse> cachedOpt = findValidCachedSummary(patientId, snapshot.recordsHash());
            if (cachedOpt.isPresent()) {
                AiSummaryResponse cached = cachedOpt.get();
                cached.setCached(true);
                aiAuditService.logAiAction(
                        username, patientId, "GENERATE_SUMMARY_CACHED", model, true, null, cached.getSources());
                return new StartOutcome(true, AiSummaryStatusResponse.ready(cached, true));
            }
        }

        return enqueueIfNeeded(patientId, jobKey, username, snapshot);
    }

    public AiSummaryStatusResponse getSummaryStatus(UUID patientId, String username, String question) {
        // 1. Authorize access BEFORE checking job state or cache
        authorizationService.checkAccess(username, patientId);
        // 1b. Enforce pilot consent requirement
        consentService.enforceConsentIfRequired(username, patientId, "AI_SUMMARY");

        ContextSnapshot snapshot = loadContextSnapshot(patientId, question);
        String currentHash = snapshot.recordsHash();
        JobKey jobKey = new JobKey(patientId, normalizeQuestionKey(question));

        JobState job = jobs.get(jobKey);
        if (job != null) {
            if ("pending".equals(job.status)) {
                return AiSummaryStatusResponse.pending(job.startedAt);
            }
            if ("failed".equals(job.status) && currentHash.equals(job.recordsHash)) {
                return AiSummaryStatusResponse.failed(job.error);
            }
            if ("ready".equals(job.status) && currentHash.equals(job.recordsHash) && job.summary != null) {
                boolean fromCache = job.servedReady.getAndSet(true);
                AiSummaryResponse copy = copyWithCachedFlag(job.summary, fromCache);
                return AiSummaryStatusResponse.ready(copy, fromCache);
            }
        }

        Optional<AiSummaryResponse> cachedOpt = findValidCachedSummary(patientId, currentHash);
        if (cachedOpt.isPresent()) {
            AiSummaryResponse cached = cachedOpt.get();
            cached.setCached(true);
            return AiSummaryStatusResponse.ready(cached, true);
        }

        return AiSummaryStatusResponse.idle();
    }

    public AiPrewarmResponse prewarmSummaries(String adminUsername, AiPrewarmRequest request) {
        boolean forceRegenerate = request != null && request.forceRegenerate();
        List<UUID> targetIds;
        if (request != null && request.patientIds() != null && !request.patientIds().isEmpty()) {
            targetIds = request.patientIds().stream().distinct().toList();
        } else {
            targetIds = readTx.execute(status ->
                    patientRepository.findAll().stream().map(Patient::getId).toList());
            if (targetIds == null) {
                targetIds = List.of();
            }
        }

        int queued = 0;
        int alreadyCached = 0;
        int notFound = 0;
        List<UUID> queuedIds = new ArrayList<>();

        for (UUID patientId : targetIds) {
            try {
                ContextSnapshot snapshot = loadContextSnapshot(patientId, null);
                if (forceRegenerate) {
                    clearCacheForPatient(patientId);
                } else if (findValidCachedSummary(patientId, snapshot.recordsHash()).isPresent()) {
                    alreadyCached++;
                    continue;
                }
                enqueueIfNeeded(patientId, new JobKey(patientId, ""), adminUsername, snapshot);
                queued++;
                queuedIds.add(patientId);
            } catch (ResourceNotFoundException e) {
                notFound++;
            }
        }

        return new AiPrewarmResponse(queued, alreadyCached, notFound, targetIds.size(), List.copyOf(queuedIds));
    }

    public void clearCacheForPatient(UUID patientId) {
        writeTx.executeWithoutResult(status -> {
            cacheRepository.deleteByPatientId(patientId);
            cacheRepository.flush();
        });
    }

    /**
     * Removes any in-memory job status for a deleted patient so stale summaries cannot linger in memory.
     */
    public void evictPatientState(UUID patientId) {
        jobs.keySet().removeIf(key -> patientId.equals(key.patientId()));
    }

    /**
     * Clears in-memory job states (intended for test isolation).
     */
    void clearInMemoryJobs() {
        jobs.clear();
    }

    private StartOutcome enqueueIfNeeded(UUID patientId, JobKey jobKey, String username, ContextSnapshot snapshot) {
        Instant now = Instant.now();
        AtomicBoolean shouldSubmit = new AtomicBoolean(false);
        JobState activeState = jobs.compute(jobKey, (k, existing) -> {
            if (existing != null && "pending".equals(existing.status)
                    && snapshot.recordsHash().equals(existing.recordsHash)) {
                return existing;
            }
            shouldSubmit.set(true);
            return JobState.pending(snapshot.recordsHash(), now);
        });

        if (shouldSubmit.get()) {
            workerExecutor.submit(() -> runSummaryJob(patientId, jobKey, username, snapshot, activeState));
        }

        return new StartOutcome(false, AiSummaryStatusResponse.pending(activeState.startedAt));
    }

    private AiSummaryResponse buildAndPersistDeterministicResponse(
            UUID patientId,
            String username,
            ContextSnapshot snapshot,
            boolean saveToCache) {
        List<SummaryStatement> recordStatements = snapshot.context().recordFacts() != null
                ? snapshot.context().recordFacts()
                : List.of();
        List<SummaryStatement> statements;
        String summaryText;
        String generatedBy;
        if (snapshot.routedAnswer() != null) {
            List<SummaryStatement> combined = new ArrayList<>(recordStatements.size() + snapshot.routedAnswer().statements().size());
            combined.addAll(recordStatements);
            combined.addAll(snapshot.routedAnswer().statements());
            statements = List.copyOf(combined);
            summaryText = snapshot.routedAnswer().summaryText();
            generatedBy = PatientAiService.GENERATED_BY_ROUTED;
        } else {
            statements = List.copyOf(recordStatements);
            summaryText = recordStatements.isEmpty()
                    ? AiSummaryStatementParser.NOT_IN_RECORD
                    : recordStatements.get(0).text();
            generatedBy = PatientAiService.GENERATED_BY_SNAPSHOT;
        }

        Instant generatedAt = Instant.now();
        AiSummaryResponse response = new AiSummaryResponse(
                null,
                patientId,
                summaryText,
                statements,
                snapshot.context().sourceReferences(),
                generatedBy,
                true,
                AiSummaryResponse.STANDARD_DISCLAIMER,
                generatedAt
        );
        response.setCached(false);

        writeTx.executeWithoutResult(status -> {
            AiAuditLog auditLog = aiAuditService.logAiAction(
                    username, patientId, "GENERATE_SUMMARY", generatedBy, true, null, response.getSources());
            UUID auditLogId = auditLog != null ? auditLog.getId() : null;
            response.setAuditLogId(auditLogId);

            if (saveToCache) {
                String summaryJson = serializeSummary(response);
                Patient managedPatient = patientRepository.findById(patientId)
                        .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));
                AiSummaryCache cacheEntry = cacheRepository.findByPatientId(patientId)
                        .map(existing -> {
                            existing.setRecordsHash(snapshot.recordsHash());
                            existing.setSummaryJson(summaryJson);
                            existing.setAuditLogId(auditLogId);
                            existing.setCreatedAt(generatedAt);
                            return existing;
                        })
                        .orElseGet(() -> new AiSummaryCache(
                                managedPatient, snapshot.recordsHash(), summaryJson, auditLogId, generatedAt));
                cacheRepository.save(cacheEntry);
            }
        });

        return response;
    }

    private void runSummaryJob(UUID patientId, JobKey jobKey, String username, ContextSnapshot snapshot, JobState expectedPending) {
        try {
            if (!snapshot.requiresLlm()) {
                boolean saveToCache = snapshot.routedAnswer() == null;
                AiSummaryResponse response = buildAndPersistDeterministicResponse(patientId, username, snapshot, saveToCache);
                jobs.compute(jobKey, (k, current) ->
                        current == expectedPending
                                ? JobState.ready(snapshot.recordsHash(), expectedPending.startedAt, response)
                                : current);
                return;
            }

            if (!llmProvider.isAvailable()) {
                throw new LlmProviderException("AI service is currently unavailable.");
            }

            LlmGenerationResult generation = llmProvider.generate(snapshot.context().promptText());
            String llmResponse = (generation != null && generation.text() != null)
                    ? generation.text()
                    : llmProvider.generateText(snapshot.context().promptText());

            if (llmResponse == null) {
                throw new LlmProviderException("AI provider returned an empty response.");
            }

            List<SummaryStatement> recordStatements = snapshot.context().recordFacts() != null
                    ? snapshot.context().recordFacts()
                    : List.of();
            List<SummaryStatement> aiStatements = snapshot.context().isOverviewMode()
                    ? statementParser.parseOverview(llmResponse, snapshot.context().overviewMetadata())
                    : statementParser.parse(
                            llmResponse,
                            snapshot.context().sourceReferences(),
                            AiSummaryStatementParser.DEFAULT_MAX_QUESTION_STATEMENTS);
            List<SummaryStatement> statements = new ArrayList<>(recordStatements.size() + aiStatements.size());
            statements.addAll(recordStatements);
            statements.addAll(aiStatements);

            String summaryText = (aiStatements.size() == 1
                    && AiSummaryStatementParser.NOT_IN_RECORD.equals(aiStatements.get(0).text()))
                    ? AiSummaryStatementParser.NOT_IN_RECORD
                    : llmResponse.trim();

            Instant generatedAt = Instant.now();
            AiSummaryResponse response = new AiSummaryResponse(
                    null,
                    patientId,
                    summaryText,
                    List.copyOf(statements),
                    snapshot.context().sourceReferences(),
                    "Ollama (" + model + ")",
                    true,
                    AiSummaryResponse.STANDARD_DISCLAIMER,
                    generatedAt
            );
            response.setCached(false);
            response.setGenerationMetrics(generation);

            // Persist audit log (metadata only) and summary cache inside a short write transaction
            writeTx.executeWithoutResult(status -> {
                AiAuditLog auditLog = generation != null
                        ? aiAuditService.logAiAction(
                                username, patientId, "GENERATE_SUMMARY", model, true, null,
                                response.getSources(), generation)
                        : aiAuditService.logAiAction(
                                username, patientId, "GENERATE_SUMMARY", model, true, null,
                                response.getSources());
                UUID auditLogId = auditLog != null ? auditLog.getId() : null;
                response.setAuditLogId(auditLogId);

                String summaryJson = serializeSummary(response);
                Patient managedPatient = patientRepository.findById(patientId)
                        .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));

                AiSummaryCache cacheEntry = cacheRepository.findByPatientId(patientId)
                        .map(existing -> {
                            existing.setRecordsHash(snapshot.recordsHash());
                            existing.setSummaryJson(summaryJson);
                            existing.setAuditLogId(auditLogId);
                            existing.setCreatedAt(generatedAt);
                            return existing;
                        })
                        .orElseGet(() -> new AiSummaryCache(
                                managedPatient, snapshot.recordsHash(), summaryJson, auditLogId, generatedAt));
                cacheRepository.save(cacheEntry);
            });

            jobs.compute(jobKey, (k, current) ->
                    current == expectedPending
                            ? JobState.ready(snapshot.recordsHash(), expectedPending.startedAt, response)
                            : current);
        } catch (LlmProviderException e) {
            log.warn("Async AI summary failed due to provider error for patientId={}", patientId);
            safeLogFailure(username, patientId, "Provider Error");
            String genericMsg = "AI service is currently unavailable.".equals(e.getMessage())
                    ? e.getMessage()
                    : "AI service is currently unavailable.";
            jobs.compute(jobKey, (k, current) ->
                    current == expectedPending
                            ? JobState.failed(snapshot.recordsHash(), expectedPending.startedAt, genericMsg)
                            : current);
        } catch (Exception e) {
            log.error("Async AI summary failed unexpectedly for patientId={}: {}", patientId, e.getMessage());
            safeLogFailure(username, patientId, "Unexpected Error");
            jobs.compute(jobKey, (k, current) ->
                    current == expectedPending
                            ? JobState.failed(snapshot.recordsHash(), expectedPending.startedAt,
                                    "AI summary generation failed. Please try again.")
                            : current);
        }
    }

    private void safeLogFailure(String username, UUID patientId, String errorCategory) {
        try {
            writeTx.executeWithoutResult(status ->
                    aiAuditService.logAiAction(username, patientId, "GENERATE_SUMMARY", model, false, errorCategory, null));
        } catch (Exception ex) {
            log.warn("Failed to persist failure audit log for patientId={}: {}", patientId, ex.getMessage());
        }
    }

    private ContextSnapshot loadContextSnapshot(UUID patientId, String userQuestion) {
        return readTx.execute(status -> {
            Patient patient = patientRepository.findById(patientId)
                    .orElseThrow(() -> new ResourceNotFoundException("Patient not found"));
            List<Observation> observations = clinicalService.getObservations(patientId);
            List<Encounter> encounters = clinicalService.getEncounters(patientId);
            List<Medication> medications = clinicalService.getMedications(patientId);
            List<Condition> conditions = clinicalService.getConditions(patientId);
            List<Allergy> allergies = clinicalService.getAllergies(patientId);

            boolean hasQuestion = userQuestion != null && !userQuestion.isBlank();
            ClinicalQuestionRouter.RoutedAnswer routed = hasQuestion
                    ? questionRouter.tryRoute(userQuestion, allergies, conditions, medications, encounters, observations)
                            .orElse(null)
                    : null;
            boolean requiresLlm = hasQuestion ? (routed == null) : defaultOverviewEnabled;

            PatientContext context = contextBuilder.buildContext(
                    patient, observations, encounters, medications, conditions, allergies, userQuestion);
            String hash = computeRecordsHash(context);
            return new ContextSnapshot(patient, context, hash, userQuestion, routed, requiresLlm);
        });
    }

    private String normalizeQuestionKey(String question) {
        return question == null ? "" : question.trim();
    }

    private Optional<AiSummaryResponse> findValidCachedSummary(UUID patientId, String expectedHash) {
        return readTx.execute(status -> {
            Optional<AiSummaryCache> entryOpt = cacheRepository.findByPatientId(patientId);
            if (entryOpt.isEmpty()) {
                return Optional.empty();
            }
            AiSummaryCache entry = entryOpt.get();
            if (!expectedHash.equals(entry.getRecordsHash())) {
                return Optional.empty();
            }
            try {
                AiSummaryResponse deserialized = objectMapper.readValue(entry.getSummaryJson(), AiSummaryResponse.class);
                if (deserialized.getAuditLogId() == null && entry.getAuditLogId() != null) {
                    deserialized.setAuditLogId(entry.getAuditLogId());
                }
                if (deserialized.getGeneratedAt() == null) {
                    deserialized.setGeneratedAt(entry.getCreatedAt());
                }
                deserialized.setCached(true);
                return Optional.of(deserialized);
            } catch (Exception e) {
                log.warn("Failed to deserialize cached AI summary for patientId={}; treating as cache miss", patientId);
                return Optional.empty();
            }
        });
    }

    private String serializeSummary(AiSummaryResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize AI summary for cache", e);
        }
    }

    private AiSummaryResponse copyWithCachedFlag(AiSummaryResponse src, boolean cached) {
        AiSummaryResponse copy = new AiSummaryResponse(
                src.getAuditLogId(),
                src.getPatientId(),
                src.getSummary(),
                src.getStatements(),
                src.getSources(),
                src.getGeneratedBy(),
                src.isGrounded(),
                src.getDisclaimer(),
                src.getGeneratedAt()
        );
        copy.setCached(cached);
        return copy;
    }

    String computeRecordsHash(PatientContext context) {
        StringBuilder payload = new StringBuilder();
        payload.append(model).append("|defaultOverview=").append(defaultOverviewEnabled).append("\n");
        if (context != null) {
            if (context.promptText() != null) {
                payload.append(context.promptText());
            }
            payload.append("\n---RECORD-FACTS---\n");
            if (context.recordFacts() != null) {
                for (SummaryStatement fact : context.recordFacts()) {
                    payload.append(fact.origin()).append("|").append(fact.text()).append("|");
                    for (PatientContext.SourceReference src : fact.sources()) {
                        payload.append(src.resourceType()).append("/").append(src.resourceId())
                                .append(":").append(src.date() != null ? src.date() : "").append(",");
                    }
                    payload.append("\n");
                }
            }
        }
        return sha256Hex(payload.toString());
    }

    String computeRecordsHash(String promptText) {
        return sha256Hex(model + "\n" + (promptText != null ? promptText : ""));
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
