package com.fhirplatform.patient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Persists metadata-only patient access and deletion audit entries.
 * Uses {@code REQUIRES_NEW} so denied-access audit entries still commit when the caller throws.
 */
@Service
public class PatientAccessAuditService {

    private static final Logger log = LoggerFactory.getLogger(PatientAccessAuditService.class);

    private final PatientAccessAuditLogRepository auditLogRepository;

    public PatientAccessAuditService(PatientAccessAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PatientAccessAuditLog record(String userEmail, UUID patientId, String action, String outcome) {
        String actor = (userEmail != null && !userEmail.isBlank()) ? userEmail : "system";
        PatientAccessAuditLog entry = new PatientAccessAuditLog(actor, patientId, action, outcome);
        PatientAccessAuditLog saved = auditLogRepository.save(entry);
        log.info("Patient audit: action={} outcome={} user={} patientId={}", action, outcome, actor, patientId);
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<PatientAccessAuditLog> getRecentAuditLogs(Pageable pageable) {
        return auditLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
}
