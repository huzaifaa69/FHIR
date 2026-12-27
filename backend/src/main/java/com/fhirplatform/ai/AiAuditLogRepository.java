package com.fhirplatform.ai;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AiAuditLogRepository extends JpaRepository<AiAuditLog, UUID> {
    List<AiAuditLog> findByPatientId(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
