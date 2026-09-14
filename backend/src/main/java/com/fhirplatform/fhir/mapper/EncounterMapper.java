package com.fhirplatform.fhir.mapper;

import com.fhirplatform.patient.Patient;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class EncounterMapper {

    public com.fhirplatform.encounter.Encounter mapToInternal(org.hl7.fhir.r4.model.Encounter fhirEncounter, Patient patient) {
        if (fhirEncounter == null) {
            return null;
        }

        String fhirId = fhirEncounter.getIdElement().getIdPart();
        String status = fhirEncounter.hasStatus() ? fhirEncounter.getStatus().toCode() : null;
        
        String classCode = null;
        if (fhirEncounter.hasClass_() && fhirEncounter.getClass_().hasCode()) {
            classCode = fhirEncounter.getClass_().getCode();
        }
        
        Instant startTime = null;
        Instant endTime = null;
        if (fhirEncounter.hasPeriod()) {
            if (fhirEncounter.getPeriod().hasStart()) {
                startTime = fhirEncounter.getPeriod().getStart().toInstant();
            }
            if (fhirEncounter.getPeriod().hasEnd()) {
                endTime = fhirEncounter.getPeriod().getEnd().toInstant();
            }
        }

        com.fhirplatform.encounter.Encounter encounter = new com.fhirplatform.encounter.Encounter(
                fhirId, patient, status, classCode, startTime, endTime
        );
        encounter.setLastSyncedAt(Instant.now());
        
        return encounter;
    }
}
