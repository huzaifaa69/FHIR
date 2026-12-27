package com.fhirplatform.encounter;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EncounterRepository extends JpaRepository<Encounter, UUID> {
    Optional<Encounter> findByFhirId(String fhirId);
    List<Encounter> findByPatientIdOrderByStartTimeDesc(UUID patientId);

    @Query("SELECT e.patient.id, MAX(e.startTime) FROM Encounter e " +
           "WHERE e.patient.id IN :patientIds GROUP BY e.patient.id")
    List<Object[]> findLastVisitDatesByPatientIds(@Param("patientIds") Collection<UUID> patientIds);

    void deleteByPatientId(UUID patientId);
}
