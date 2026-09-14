package com.fhirplatform.ai;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AiAuditService {

    private final AiAuditLogRepository auditLogRepository;

    public AiAuditService(AiAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Async
    public void logAiAction(String userEmail, UUID patientId, String action, String model, boolean success, String errorMessage, List<PatientContext.SourceReference> sources) {
        String sourceStr = "";
        if (sources != null && !sources.isEmpty()) {
            sourceStr = sources.stream()
                    .map(s -> s.resourceType() + "/" + s.resourceId())
                    .collect(Collectors.joining(","));
        }

        // Ensure we don't exceed column length if there are too many sources
        if (sourceStr.length() > 1950) {
            sourceStr = sourceStr.substring(0, 1950) + "...(truncated)";
        }

        AiAuditLog log = new AiAuditLog(
                userEmail != null ? userEmail : "system",
                patientId,
                action,
                model,
                success,
                errorMessage,
                sourceStr
        );
        auditLogRepository.save(log);
    }
}
