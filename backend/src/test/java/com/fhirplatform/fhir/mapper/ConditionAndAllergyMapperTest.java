package com.fhirplatform.fhir.mapper;

import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.patient.Patient;
import org.hl7.fhir.r4.model.AllergyIntolerance;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Period;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class ConditionAndAllergyMapperTest {

    private final ConditionMapper conditionMapper = new ConditionMapper();
    private final AllergyIntoleranceMapper allergyMapper = new AllergyIntoleranceMapper();
    private final Patient patient = new Patient("p-1", "Asha", "Rao", LocalDate.of(1978, 4, 12), "female");

    @Test
    void mapsConditionWithAllFieldsAndPreservesLongTextWithoutTruncation() {
        String longDisplay = "Type 2 diabetes mellitus with peripheral circulatory complications and detailed longitudinal primary care notes ".repeat(4);
        assertThat(longDisplay.length()).isGreaterThan(255);

        org.hl7.fhir.r4.model.Condition fhir = new org.hl7.fhir.r4.model.Condition();
        fhir.setId("cond-1");
        fhir.setCode(new CodeableConcept().addCoding(new Coding("http://snomed.info/sct", "44054006", longDisplay)));
        fhir.setClinicalStatus(new CodeableConcept().addCoding(new Coding("http://terminology.hl7.org/CodeSystem/condition-clinical", "active", "Active")));
        fhir.setVerificationStatus(new CodeableConcept().addCoding(new Coding("http://terminology.hl7.org/CodeSystem/condition-ver-status", "confirmed", "Confirmed")));
        Instant onset = Instant.parse("2022-06-01T00:00:00Z");
        Instant recorded = Instant.parse("2022-06-02T10:15:00Z");
        fhir.setOnset(new DateTimeType(Date.from(onset)));
        fhir.setRecordedDate(Date.from(recorded));

        Condition mapped = conditionMapper.mapToInternal(fhir, patient);

        assertThat(mapped).isNotNull();
        assertThat(mapped.getFhirId()).isEqualTo("cond-1");
        assertThat(mapped.getCode()).isEqualTo("44054006");
        assertThat(mapped.getDisplay()).isEqualTo(longDisplay);
        assertThat(mapped.getClinicalStatus()).isEqualTo("active");
        assertThat(mapped.getVerificationStatus()).isEqualTo("confirmed");
        assertThat(mapped.getOnsetDate()).isEqualTo(onset);
        assertThat(mapped.getRecordedDate()).isEqualTo(recorded);
    }

    @Test
    void mapsConditionWithMissingFieldsAndOnsetPeriodGracefully() {
        assertThat(conditionMapper.mapToInternal(null, patient)).isNull();

        org.hl7.fhir.r4.model.Condition minimal = new org.hl7.fhir.r4.model.Condition();
        minimal.setId("cond-minimal");
        minimal.setCode(new CodeableConcept().setText("Essential hypertension"));
        Instant periodStart = Instant.parse("2023-01-15T00:00:00Z");
        minimal.setOnset(new Period().setStart(Date.from(periodStart)));

        Condition mapped = conditionMapper.mapToInternal(minimal, patient);

        assertThat(mapped.getFhirId()).isEqualTo("cond-minimal");
        assertThat(mapped.getCode()).isNull();
        assertThat(mapped.getDisplay()).isEqualTo("Essential hypertension");
        assertThat(mapped.getClinicalStatus()).isNull();
        assertThat(mapped.getVerificationStatus()).isNull();
        assertThat(mapped.getOnsetDate()).isEqualTo(periodStart);
        assertThat(mapped.getRecordedDate()).isNull();
    }

    @Test
    void mapsAllergyWithReactionsCriticalityAndPreservesLongTextWithoutTruncation() {
        String longSubstance = "Penicillin G benzathine and related beta-lactam antibiotic compounds ".repeat(5);
        String longReaction = "Generalized urticaria with facial angioedema and acute bronchospasm requiring emergency monitoring ".repeat(4);
        assertThat(longSubstance.length()).isGreaterThan(255);
        assertThat(longReaction.length()).isGreaterThan(255);

        AllergyIntolerance fhir = new AllergyIntolerance();
        fhir.setId("allergy-1");
        fhir.setCode(new CodeableConcept().addCoding(new Coding("http://www.nlm.nih.gov/research/umls/rxnorm", "7980", longSubstance)));
        fhir.setClinicalStatus(new CodeableConcept().addCoding(new Coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-clinical", "active", "Active")));
        fhir.setCriticality(AllergyIntolerance.AllergyIntoleranceCriticality.HIGH);
        Instant recorded = Instant.parse("2020-05-12T11:00:00Z");
        fhir.setRecordedDate(Date.from(recorded));
        fhir.addReaction()
                .addManifestation(new CodeableConcept().setText(longReaction))
                .setSeverity(AllergyIntolerance.AllergyIntoleranceSeverity.SEVERE);

        Allergy mapped = allergyMapper.mapToInternal(fhir, patient);

        assertThat(mapped).isNotNull();
        assertThat(mapped.getFhirId()).isEqualTo("allergy-1");
        assertThat(mapped.getSubstanceCode()).isEqualTo("7980");
        assertThat(mapped.getSubstanceDisplay()).isEqualTo(longSubstance);
        assertThat(mapped.getClinicalStatus()).isEqualTo("active");
        assertThat(mapped.getCriticality()).isEqualTo("high");
        assertThat(mapped.getReactionText()).isEqualTo(longReaction + " (severe)");
        assertThat(mapped.getRecordedDate()).isEqualTo(recorded);
    }

    @Test
    void mapsAllergyWithMissingFieldsGracefully() {
        assertThat(allergyMapper.mapToInternal(null, patient)).isNull();

        AllergyIntolerance minimal = new AllergyIntolerance();
        minimal.setId("allergy-minimal");
        minimal.setCode(new CodeableConcept().setText("Sulfa drugs"));

        Allergy mapped = allergyMapper.mapToInternal(minimal, patient);

        assertThat(mapped.getFhirId()).isEqualTo("allergy-minimal");
        assertThat(mapped.getSubstanceCode()).isNull();
        assertThat(mapped.getSubstanceDisplay()).isEqualTo("Sulfa drugs");
        assertThat(mapped.getClinicalStatus()).isNull();
        assertThat(mapped.getCriticality()).isNull();
        assertThat(mapped.getReactionText()).isNull();
        assertThat(mapped.getRecordedDate()).isNull();
    }
}
