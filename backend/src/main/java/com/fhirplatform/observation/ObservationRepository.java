package com.fhirplatform.observation;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObservationRepository extends JpaRepository<Observation, UUID> {
    Optional<Observation> findByFhirId(String fhirId);
    List<Observation> findByPatientIdOrderByEffectiveTimeDesc(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
