package com.fhirplatform.security;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserPatientAssignmentRepository extends JpaRepository<UserPatientAssignment, UUID> {

    boolean existsByUserIdAndPatientId(UUID userId, UUID patientId);

    Optional<UserPatientAssignment> findByUserIdAndPatientId(UUID userId, UUID patientId);

    List<UserPatientAssignment> findByUserId(UUID userId);

    List<UserPatientAssignment> findByPatientId(UUID patientId);

    void deleteByPatientId(UUID patientId);
}
