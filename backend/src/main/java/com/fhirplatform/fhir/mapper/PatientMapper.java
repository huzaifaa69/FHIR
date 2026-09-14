package com.fhirplatform.fhir.mapper;

import org.hl7.fhir.r4.model.Enumerations;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

@Component
public class PatientMapper {

    /**
     * Maps a HAPI FHIR Patient to the internal Patient entity.
     */
    public com.fhirplatform.patient.Patient mapToInternal(org.hl7.fhir.r4.model.Patient fhirPatient) {
        if (fhirPatient == null) {
            return null;
        }

        String fhirId = fhirPatient.getIdElement().getIdPart();
        
        String firstName = null;
        String lastName = null;
        
        if (fhirPatient.hasName() && !fhirPatient.getName().isEmpty()) {
            org.hl7.fhir.r4.model.HumanName name = fhirPatient.getName().get(0);
            if (name.hasGiven()) {
                firstName = name.getGivenAsSingleString();
            }
            if (name.hasFamily()) {
                lastName = name.getFamily();
            }
        }
        
        LocalDate birthDate = null;
        if (fhirPatient.hasBirthDate()) {
            Date bd = fhirPatient.getBirthDate();
            birthDate = bd.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        }
        
        String gender = null;
        if (fhirPatient.hasGender()) {
            gender = fhirPatient.getGender().toCode();
        }

        com.fhirplatform.patient.Patient patient = new com.fhirplatform.patient.Patient(
                fhirId, firstName, lastName, birthDate, gender
        );
        
        if (fhirPatient.hasActive()) {
            patient.setActive(fhirPatient.getActive());
        }
        
        patient.setLastSyncedAt(Instant.now());
        
        return patient;
    }
}
