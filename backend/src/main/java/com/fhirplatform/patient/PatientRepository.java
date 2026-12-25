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

    @Query("SELECT p FROM Patient p WHERE " +
           "LOWER(CONCAT(COALESCE(p.firstName, ''), ' ', COALESCE(p.lastName, ''))) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "OR LOWER(CONCAT(COALESCE(p.lastName, ''), ', ', COALESCE(p.firstName, ''))) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "OR LOWER(COALESCE(p.fhirId, '')) LIKE LOWER(CONCAT('%', :query, '%'))")
    Page<Patient> searchAll(@Param("query") String query, Pageable pageable);

    @Query("SELECT p FROM Patient p WHERE p.id IN (SELECT a.patient.id FROM UserPatientAssignment a WHERE a.user.id = :userId) AND (" +
           "LOWER(CONCAT(COALESCE(p.firstName, ''), ' ', COALESCE(p.lastName, ''))) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "OR LOWER(CONCAT(COALESCE(p.lastName, ''), ', ', COALESCE(p.firstName, ''))) LIKE LOWER(CONCAT('%', :query, '%')) " +
           "OR LOWER(COALESCE(p.fhirId, '')) LIKE LOWER(CONCAT('%', :query, '%')))")
    Page<Patient> searchAssignedToUser(@Param("userId") UUID userId, @Param("query") String query, Pageable pageable);
}
