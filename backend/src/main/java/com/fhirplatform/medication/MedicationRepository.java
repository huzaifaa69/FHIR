package com.fhirplatform.medication;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MedicationRepository extends JpaRepository<Medication, UUID> {
    Optional<Medication> findByFhirId(String fhirId);
    List<Medication> findByPatientIdOrderByAuthoredOnDesc(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
