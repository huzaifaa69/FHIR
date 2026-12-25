package com.fhirplatform.ai;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AiSummaryCacheRepository extends JpaRepository<AiSummaryCache, UUID> {
    Optional<AiSummaryCache> findByPatientId(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
