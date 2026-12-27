package com.fhirplatform.ai;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiSummaryFeedbackRepository extends JpaRepository<AiSummaryFeedback, UUID> {
    List<AiSummaryFeedback> findByPatientIdOrderByCreatedAtDesc(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
