package com.fhirplatform.appointment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {
    Optional<Appointment> findByFhirId(String fhirId);
    List<Appointment> findByPatientIdOrderByStartTimeDesc(UUID patientId);
    void deleteByPatientId(UUID patientId);
}
