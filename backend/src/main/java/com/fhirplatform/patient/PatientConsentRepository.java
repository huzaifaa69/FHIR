package com.fhirplatform.patient;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PatientConsentRepository extends JpaRepository<PatientConsent, UUID> {

    Optional<PatientConsent> findByPatientId(UUID patientId);

    boolean existsByPatientIdAndConsentRecordedTrue(UUID patientId);

    @Query("SELECT c.patient.id FROM PatientConsent c WHERE c.patient.id IN :patientIds AND c.consentRecorded = true")
    List<UUID> findConsentedPatientIds(@Param("patientIds") Collection<UUID> patientIds);

    void deleteByPatientId(UUID patientId);
}
