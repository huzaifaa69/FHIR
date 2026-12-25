package com.fhirplatform.allergy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllergyRepository extends JpaRepository<Allergy, UUID> {
    Optional<Allergy> findByFhirId(String fhirId);
    List<Allergy> findByPatientIdOrderByRecordedDateDesc(UUID patientId);
}
