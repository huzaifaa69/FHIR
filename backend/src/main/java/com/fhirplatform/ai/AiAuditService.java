package com.fhirplatform.ai;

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
        return auditLogRepository.save(logEntry);
    }
}
