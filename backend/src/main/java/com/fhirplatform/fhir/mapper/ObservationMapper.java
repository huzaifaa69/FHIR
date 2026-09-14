package com.fhirplatform.fhir.mapper;

import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.patient.Patient;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class ObservationMapper {

    public com.fhirplatform.observation.Observation mapToInternal(
            org.hl7.fhir.r4.model.Observation fhirObs, Patient patient, Encounter encounter) {
        
        if (fhirObs == null) {
            return null;
        }

        String fhirId = fhirObs.getIdElement().getIdPart();
        String status = fhirObs.hasStatus() ? fhirObs.getStatus().toCode() : null;
        
        String category = null;
        if (fhirObs.hasCategory() && !fhirObs.getCategory().isEmpty()) {
            org.hl7.fhir.r4.model.CodeableConcept cat = fhirObs.getCategory().get(0);
            if (cat.hasCoding() && !cat.getCoding().isEmpty()) {
                category = cat.getCoding().get(0).getCode();
            }
        }
        
        String code = null;
        String codeDisplay = null;
        if (fhirObs.hasCode() && fhirObs.getCode().hasCoding() && !fhirObs.getCode().getCoding().isEmpty()) {
            code = fhirObs.getCode().getCoding().get(0).getCode();
            codeDisplay = fhirObs.getCode().getCoding().get(0).getDisplay();
            if (codeDisplay == null && fhirObs.getCode().hasText()) {
                codeDisplay = fhirObs.getCode().getText();
            }
        }
        
        String value = null;
        String unit = null;
        if (fhirObs.hasValueQuantity()) {
            org.hl7.fhir.r4.model.Quantity q = fhirObs.getValueQuantity();
            if (q.hasValue()) {
                value = q.getValue().toString();
            }
            if (q.hasUnit()) {
                unit = q.getUnit();
            }
        } else if (fhirObs.hasValueCodeableConcept()) {
            org.hl7.fhir.r4.model.CodeableConcept c = fhirObs.getValueCodeableConcept();
            if (c.hasText()) {
                value = c.getText();
            } else if (c.hasCoding() && !c.getCoding().isEmpty()) {
                value = c.getCoding().get(0).getDisplay();
            }
        } else if (fhirObs.hasValueStringType()) {
            value = fhirObs.getValueStringType().getValue();
        }
        
        Instant effectiveTime = null;
        if (fhirObs.hasEffectiveDateTimeType()) {
            effectiveTime = fhirObs.getEffectiveDateTimeType().getValue().toInstant();
        }

        com.fhirplatform.observation.Observation obs = new com.fhirplatform.observation.Observation(
                fhirId, patient, encounter, status, category, code, codeDisplay, value, unit, effectiveTime
        );
        obs.setLastSyncedAt(Instant.now());
        
        return obs;
    }
}
