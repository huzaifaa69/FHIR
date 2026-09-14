package com.fhirplatform.encounter;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EncounterRepository extends JpaRepository<Encounter, UUID> {
    Optional<Encounter> findByFhirId(String fhirId);
    List<Encounter> findByPatientIdOrderByStartTimeDesc(UUID patientId);
}
