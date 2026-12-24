package com.fhirplatform.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persists metadata-only audit logs for AI operations.
 * Never logs prompts, clinical record text, or summary content (PHI).
 */
@Service
public class AiAuditService {

    private static final Logger log = LoggerFactory.getLogger(AiAuditService.class);

    private final AiAuditLogRepository auditLogRepository;

    public AiAuditService(AiAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public AiAuditLog logAiAction(String userEmail,
                                  UUID patientId,
                                  String action,
                                  String model,
                                  boolean success,
                                  String errorMessage,
                                  List<PatientContext.SourceReference> sources) {
        return logAiAction(userEmail, patientId, action, model, success, errorMessage, sources, null);
    }

    public AiAuditLog logAiAction(String userEmail,
                                  UUID patientId,
                                  String action,
                                  String model,
                                  boolean success,
                                  String errorMessage,
                                  List<PatientContext.SourceReference> sources,
                                  LlmGenerationResult metrics) {
        String sourceStr = "";
        if (sources != null && !sources.isEmpty()) {
            sourceStr = sources.stream()
                    .map(s -> s.resourceType() + "/" + s.resourceId())
                    .collect(Collectors.joining(","));
        }

        if (sourceStr.length() > 1950) {
            sourceStr = sourceStr.substring(0, 1950) + "...(truncated)";
        }

        AiAuditLog logEntry = new AiAuditLog(
                userEmail != null ? userEmail : "system",
                patientId,
                action,
                model,
                success,
                errorMessage,
                sourceStr
        );

        if (metrics != null) {
            logEntry.setPromptEvalCount(metrics.promptEvalCount());
            logEntry.setEvalCount(metrics.evalCount());
            logEntry.setDurationMs(metrics.durationMs());
            logEntry.setNumCtx(metrics.numCtx());
            if (metrics.promptEvalCount() != null && metrics.numCtx() != null) {
                boolean truncated = metrics.promptEvalCount() >= metrics.numCtx();
                logEntry.setPromptTruncated(truncated);
                if (truncated) {
                    log.warn("AI prompt reached/exceeded context window: prompt_eval_count={} >= num_ctx={} (patientId={}, model={})",
                            metrics.promptEvalCount(), metrics.numCtx(), patientId, model);
                }
            }
        }

        return auditLogRepository.save(logEntry);
    }
}
