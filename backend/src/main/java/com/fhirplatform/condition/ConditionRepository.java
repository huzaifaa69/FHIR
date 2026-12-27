package com.fhirplatform.condition;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConditionRepository extends JpaRepository<Condition, UUID> {
    Optional<Condition> findByFhirId(String fhirId);
    List<Condition> findByPatientIdOrderByRecordedDateDesc(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
