package com.fhirplatform.fhir.mapper;

import com.fhirplatform.patient.Patient;
import org.hl7.fhir.r4.model.AllergyIntolerance;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class AllergyIntoleranceMapper {

    public com.fhirplatform.allergy.Allergy mapToInternal(
            AllergyIntolerance fhirAllergy, Patient patient) {

        if (fhirAllergy == null) {
            return null;
        }

        String fhirId = fhirAllergy.hasIdElement() ? fhirAllergy.getIdElement().getIdPart() : null;

        String substanceCode = null;
        String substanceDisplay = null;
        if (fhirAllergy.hasCode()) {
            CodeableConcept cc = fhirAllergy.getCode();
            if (cc.hasCoding() && !cc.getCoding().isEmpty()) {
                substanceCode = cc.getCoding().get(0).getCode();
                substanceDisplay = cc.getCoding().get(0).getDisplay();
            }
            if ((substanceDisplay == null || substanceDisplay.isBlank()) && cc.hasText()) {
                substanceDisplay = cc.getText();
            }
        }

        String clinicalStatus = extractCodeOrText(fhirAllergy.hasClinicalStatus() ? fhirAllergy.getClinicalStatus() : null);
        String criticality = fhirAllergy.hasCriticality() ? fhirAllergy.getCriticality().toCode() : null;
        String reactionText = extractReactionText(fhirAllergy);

        Instant recordedDate = null;
        if (fhirAllergy.hasRecordedDate() && fhirAllergy.getRecordedDate() != null) {
            recordedDate = fhirAllergy.getRecordedDate().toInstant();
        }

        com.fhirplatform.allergy.Allergy allergy = new com.fhirplatform.allergy.Allergy(
                fhirId,
                patient,
                truncate(substanceCode, 100),
                substanceDisplay,
                truncate(clinicalStatus, 50),
                truncate(criticality, 50),
                reactionText,
                recordedDate
        );
        allergy.setLastSyncedAt(Instant.now());
        return allergy;
    }

    private String extractReactionText(AllergyIntolerance fhirAllergy) {
        if (!fhirAllergy.hasReaction()) {
            return null;
        }
        List<String> reactionParts = new ArrayList<>();
        for (AllergyIntolerance.AllergyIntoleranceReactionComponent reaction : fhirAllergy.getReaction()) {
            List<String> details = new ArrayList<>();
            if (reaction.hasManifestation()) {
                for (CodeableConcept m : reaction.getManifestation()) {
                    String label = extractDisplayOrText(m);
                    if (label != null && !label.isBlank()) {
                        details.add(label);
                    }
                }
            }
            if (reaction.hasDescription() && !reaction.getDescription().isBlank()) {
                if (!details.contains(reaction.getDescription())) {
                    details.add(reaction.getDescription());
                }
            }
            if (!details.isEmpty()) {
                String joined = String.join(", ", details);
                if (reaction.hasSeverity()) {
                    joined = joined + " (" + reaction.getSeverity().toCode() + ")";
                }
                reactionParts.add(joined);
            } else if (reaction.hasSeverity()) {
                reactionParts.add(reaction.getSeverity().toCode());
            }
        }
        return reactionParts.isEmpty() ? null : String.join("; ", reactionParts);
    }

    private String extractDisplayOrText(CodeableConcept cc) {
        if (cc == null) {
            return null;
        }
        if (cc.hasText() && !cc.getText().isBlank()) {
            return cc.getText();
        }
        if (cc.hasCoding() && !cc.getCoding().isEmpty()) {
            String d = cc.getCoding().get(0).getDisplay();
            if (d != null && !d.isBlank()) {
                return d;
            }
            return cc.getCoding().get(0).getCode();
        }
        return null;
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
