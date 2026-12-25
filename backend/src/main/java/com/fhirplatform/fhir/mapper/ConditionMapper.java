package com.fhirplatform.fhir.mapper;

import com.fhirplatform.patient.Patient;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class ConditionMapper {

    public com.fhirplatform.condition.Condition mapToInternal(
            org.hl7.fhir.r4.model.Condition fhirCondition, Patient patient) {

        if (fhirCondition == null) {
            return null;
        }

        String fhirId = fhirCondition.hasIdElement() ? fhirCondition.getIdElement().getIdPart() : null;

        String code = null;
        String display = null;
        if (fhirCondition.hasCode()) {
            CodeableConcept cc = fhirCondition.getCode();
            if (cc.hasCoding() && !cc.getCoding().isEmpty()) {
                code = cc.getCoding().get(0).getCode();
                display = cc.getCoding().get(0).getDisplay();
            }
            if ((display == null || display.isBlank()) && cc.hasText()) {
                display = cc.getText();
            }
        }

        String clinicalStatus = extractCodeOrText(fhirCondition.hasClinicalStatus() ? fhirCondition.getClinicalStatus() : null);
        String verificationStatus = extractCodeOrText(fhirCondition.hasVerificationStatus() ? fhirCondition.getVerificationStatus() : null);

        Instant onsetDate = null;
        if (fhirCondition.hasOnsetDateTimeType() && fhirCondition.getOnsetDateTimeType().getValue() != null) {
            onsetDate = fhirCondition.getOnsetDateTimeType().getValue().toInstant();
        } else if (fhirCondition.hasOnsetPeriod() && fhirCondition.getOnsetPeriod().hasStart()) {
            onsetDate = fhirCondition.getOnsetPeriod().getStart().toInstant();
        }

        Instant recordedDate = null;
        if (fhirCondition.hasRecordedDate() && fhirCondition.getRecordedDate() != null) {
            recordedDate = fhirCondition.getRecordedDate().toInstant();
        }

        com.fhirplatform.condition.Condition condition = new com.fhirplatform.condition.Condition(
                fhirId,
                patient,
                truncate(code, 100),
                display,
                truncate(clinicalStatus, 50),
                truncate(verificationStatus, 50),
                onsetDate,
                recordedDate
        );
        condition.setLastSyncedAt(Instant.now());
        return condition;
    }

    private String extractCodeOrText(CodeableConcept cc) {
        if (cc == null) {
            return null;
        }
        if (cc.hasCoding() && !cc.getCoding().isEmpty()) {
            String c = cc.getCoding().get(0).getCode();
            if (c != null && !c.isBlank()) {
                return c;
            }
            String d = cc.getCoding().get(0).getDisplay();
            if (d != null && !d.isBlank()) {
                return d;
            }
        }
        return cc.hasText() ? cc.getText() : null;
    }

    private String truncate(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) {
            return s;
        }
        return s.substring(0, maxLen);
    }
}
