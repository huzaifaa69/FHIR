package com.fhirplatform.fhir.mapper;

import com.fhirplatform.patient.Patient;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class AppointmentMapper {

    public com.fhirplatform.appointment.Appointment mapToInternal(
            org.hl7.fhir.r4.model.Appointment fhirAppointment, Patient patient) {
        
        if (fhirAppointment == null) {
            return null;
        }

        String fhirId = fhirAppointment.getIdElement().getIdPart();
        String status = fhirAppointment.hasStatus() ? fhirAppointment.getStatus().toCode() : null;
        String description = fhirAppointment.hasDescription() ? fhirAppointment.getDescription() : null;
        
        Instant startTime = null;
        if (fhirAppointment.hasStart()) {
            startTime = fhirAppointment.getStart().toInstant();
        }
        
        Instant endTime = null;
        if (fhirAppointment.hasEnd()) {
            endTime = fhirAppointment.getEnd().toInstant();
        }

        com.fhirplatform.appointment.Appointment appointment = new com.fhirplatform.appointment.Appointment(
                fhirId, patient, status, description, startTime, endTime
        );
        appointment.setLastSyncedAt(Instant.now());
        
        return appointment;
    }
}
