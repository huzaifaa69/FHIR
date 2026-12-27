package com.fhirplatform.patient;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PatientAccessAuditLogRepository extends JpaRepository<PatientAccessAuditLog, UUID> {

    List<PatientAccessAuditLog> findByPatientIdOrderByCreatedAtDesc(UUID patientId);

    Page<PatientAccessAuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
