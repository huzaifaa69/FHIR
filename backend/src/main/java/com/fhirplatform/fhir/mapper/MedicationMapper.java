package com.fhirplatform.fhir.mapper;

import com.fhirplatform.patient.Patient;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class MedicationMapper {

    public com.fhirplatform.medication.Medication mapToInternal(
            org.hl7.fhir.r4.model.MedicationRequest fhirMedication, Patient patient) {
        
        if (fhirMedication == null) {
            return null;
        }

        String fhirId = fhirMedication.getIdElement().getIdPart();
        String status = fhirMedication.hasStatus() ? fhirMedication.getStatus().toCode() : null;
        String intent = fhirMedication.hasIntent() ? fhirMedication.getIntent().toCode() : null;
        
        String medCode = null;
        String medDisplay = null;
        
        if (fhirMedication.hasMedicationCodeableConcept()) {
            org.hl7.fhir.r4.model.CodeableConcept cc = fhirMedication.getMedicationCodeableConcept();
            if (cc.hasCoding() && !cc.getCoding().isEmpty()) {
                medCode = cc.getCoding().get(0).getCode();
                medDisplay = cc.getCoding().get(0).getDisplay();
            }
            if (medDisplay == null && cc.hasText()) {
                medDisplay = cc.getText();
            }
        }
        
        String dosageInstruction = null;
        if (fhirMedication.hasDosageInstruction() && !fhirMedication.getDosageInstruction().isEmpty()) {
            org.hl7.fhir.r4.model.Dosage dosage = fhirMedication.getDosageInstruction().get(0);
            if (dosage.hasText()) {
                dosageInstruction = dosage.getText();
            }
        }
        
        Instant authoredOn = null;
        if (fhirMedication.hasAuthoredOn()) {
            authoredOn = fhirMedication.getAuthoredOn().toInstant();
        }

        com.fhirplatform.medication.Medication medication = new com.fhirplatform.medication.Medication(
                fhirId,
                patient,
                truncate(status, 50),
                truncate(intent, 50),
                truncate(medCode, 100),
                truncate(medDisplay, 255),
                dosageInstruction,
                authoredOn
        );
        medication.setLastSyncedAt(Instant.now());

        return medication;
    }

    private String truncate(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) {
            return s;
        }
        return s.substring(0, maxLen);
    }
}
