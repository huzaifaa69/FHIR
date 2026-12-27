package com.fhirplatform.allergy;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllergyRepository extends JpaRepository<Allergy, UUID> {
    Optional<Allergy> findByFhirId(String fhirId);
    List<Allergy> findByPatientIdOrderByRecordedDateDesc(UUID patientId);

    @Query("SELECT a.patient.id, COUNT(a), " +
           "SUM(CASE WHEN LOWER(COALESCE(a.criticality, '')) = 'high' THEN 1 ELSE 0 END) " +
           "FROM Allergy a WHERE a.patient.id IN :patientIds GROUP BY a.patient.id")
    List<Object[]> countAllergiesByPatientIds(@Param("patientIds") Collection<UUID> patientIds);

    void deleteByPatientId(UUID patientId);
}
