package com.fhirplatform.fhir.mapper;

import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.patient.Patient;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
        } else if (fhirObs.hasCode() && fhirObs.getCode().hasText()) {
            codeDisplay = fhirObs.getCode().getText();
        }

        String value = null;
        String unit = null;
        if (fhirObs.hasValueQuantity()) {
            org.hl7.fhir.r4.model.Quantity q = fhirObs.getValueQuantity();
            if (q.hasValue()) {
                value = q.getValue().toPlainString();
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
        } else if (fhirObs.hasComponent()) {
            String systolic = null;
            String diastolic = null;
            String bpUnit = null;
            List<String> parts = new ArrayList<>();
            for (org.hl7.fhir.r4.model.Observation.ObservationComponentComponent comp : fhirObs.getComponent()) {
                String compCode = (comp.hasCode() && comp.getCode().hasCoding() && !comp.getCode().getCoding().isEmpty())
                        ? comp.getCode().getCoding().get(0).getCode()
                        : null;
                String compLabel = (comp.hasCode() && comp.getCode().hasText())
                        ? comp.getCode().getText()
                        : (comp.hasCode() && comp.getCode().hasCoding() && !comp.getCode().getCoding().isEmpty()
                                ? comp.getCode().getCoding().get(0).getDisplay()
                                : compCode);
                if (comp.hasValueQuantity() && comp.getValueQuantity().hasValue()) {
                    String num = comp.getValueQuantity().getValue().toPlainString();
                    String compUnit = comp.getValueQuantity().getUnit();
                    if ("8480-6".equals(compCode)) {
                        systolic = num;
                        bpUnit = compUnit;
                    } else if ("8462-4".equals(compCode)) {
                        diastolic = num;
                        if (bpUnit == null) bpUnit = compUnit;
                    }
                    parts.add((compLabel != null ? compLabel + ": " : "") + num + (compUnit != null ? " " + compUnit : ""));
                } else if (comp.hasValueCodeableConcept() && comp.getValueCodeableConcept().hasText()) {
                    parts.add((compLabel != null ? compLabel + ": " : "") + comp.getValueCodeableConcept().getText());
                } else if (comp.hasValueStringType()) {
                    parts.add((compLabel != null ? compLabel + ": " : "") + comp.getValueStringType().getValue());
                }
            }
            if (systolic != null && diastolic != null) {
                value = systolic + "/" + diastolic;
                unit = bpUnit;
            } else if (!parts.isEmpty()) {
                value = String.join("; ", parts);
            }
        }

        Instant effectiveTime = null;
        if (fhirObs.hasEffectiveDateTimeType() && fhirObs.getEffectiveDateTimeType().getValue() != null) {
            effectiveTime = fhirObs.getEffectiveDateTimeType().getValue().toInstant();
        } else if (fhirObs.hasEffectiveInstantType() && fhirObs.getEffectiveInstantType().getValue() != null) {
            effectiveTime = fhirObs.getEffectiveInstantType().getValue().toInstant();
        } else if (fhirObs.hasEffectivePeriod() && fhirObs.getEffectivePeriod().hasStart()) {
            effectiveTime = fhirObs.getEffectivePeriod().getStart().toInstant();
        }

        com.fhirplatform.observation.Observation obs = new com.fhirplatform.observation.Observation(
                fhirId,
                patient,
                encounter,
                truncate(status, 50),
                truncate(category, 100),
                truncate(code, 100),
                truncate(codeDisplay, 255),
                truncate(value, 255),
                truncate(unit, 50),
                effectiveTime
        );
        obs.setLastSyncedAt(Instant.now());

        return obs;
    }

    private String truncate(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) {
            return s;
        }
        return s.substring(0, maxLen);
    }
}
