package com.fhirplatform.patient;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PatientRepository extends JpaRepository<Patient, UUID> {
    Optional<Patient> findByFhirId(String fhirId);

    @Query("SELECT p FROM Patient p WHERE p.id IN (SELECT a.patient.id FROM UserPatientAssignment a WHERE a.user.id = :userId)")
    Page<Patient> findAssignedToUser(@Param("userId") UUID userId, Pageable pageable);
}
