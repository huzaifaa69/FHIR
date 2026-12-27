package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.SummaryStatement;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import com.fhirplatform.patient.Patient;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicalQuestionRouterTest {

    private final ClinicalQuestionRouter router = new ClinicalQuestionRouter();
    private final Patient patient = new Patient("opd-patient-1", "Rameshwar", "Kulkarni", LocalDate.of(1968, 4, 14), "male");
    private final Instant ts = Instant.parse("2026-11-18T09:00:00Z");

    @Test
    void routesAllergyQuestionsDirectlyFromDatabaseIncludingEmptyAllergies() {
        Allergy penicillin = new Allergy("alg-1", patient, "7980", "Penicillin", "active", "high", "Hives", ts);
        Allergy inactive = new Allergy("alg-2", patient, "9999", "Latex", "inactive", "low", "Itch", ts);

        Optional<ClinicalQuestionRouter.RoutedAnswer> withAllergy = router.tryRoute(
                "Does the patient have any drug allergies?",
                List.of(penicillin, inactive), List.of(), List.of(), List.of(), List.of());

        assertThat(withAllergy).isPresent();
        assertThat(withAllergy.get().category()).isEqualTo("allergies");
        assertThat(withAllergy.get().statements()).hasSize(1);
        SummaryStatement stmt = withAllergy.get().statements().get(0);
        assertThat(stmt.verified()).isTrue();
        assertThat(stmt.text()).isEqualTo("Allergy to Penicillin (high criticality) — Hives.");
        assertThat(stmt.sources()).containsExactly(new SourceReference("AllergyIntolerance", "alg-1", "2026-11-18"));

        // Allergy question mentioning a drug class (NSAIDs) still routes to allergies, not drug-class
        Optional<ClinicalQuestionRouter.RoutedAnswer> nsaidAllergy = router.tryRoute(
                "Is the patient allergic to NSAIDs?",
                List.of(penicillin), List.of(), List.of(), List.of(), List.of());
        assertThat(nsaidAllergy).isPresent();
        assertThat(nsaidAllergy.get().category()).isEqualTo("allergies");

        // Zero allergies -> exact "No allergy information recorded"
        Optional<ClinicalQuestionRouter.RoutedAnswer> empty = router.tryRoute(
                "Does she have any drug allergies?",
                List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(empty).isPresent();
        assertThat(empty.get().statements()).hasSize(1);
        assertThat(empty.get().statements().get(0).text()).isEqualTo("No allergy information recorded");
        assertThat(empty.get().statements().get(0).verified()).isTrue();
    }

    @Test
    void routesMedicationClassQuestionsWithCompleteActiveListAndDisclaimerNeverYesOrNo() {
        List<Medication> meds = List.of(
                new Medication("med-1", patient, "active", "order", "1", "Metformin 500 mg", "1-0-1 after food", ts),
                new Medication("med-2", patient, "active", "order", "2", "Telmisartan 40 mg", "OD", ts),
                new Medication("med-3", patient, "stopped", "order", "3", "Aspirin 75 mg", "OD", ts)
        );

        List<String> classQuestions = List.of(
                "Does he take any blood thinners?",
                "Is the patient on antibiotics?",
                "Does the patient use steroids?",
                "Is she taking any painkillers?"
        );

        for (String q : classQuestions) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> routed = router.tryRoute(
                    q, List.of(), List.of(), meds, List.of(), List.of());
            assertThat(routed).withFailMessage("Expected drug-class routing for '%s'", q).isPresent();
            assertThat(routed.get().category()).isEqualTo("medication_class");
            SummaryStatement stmt = routed.get().statements().get(0);
            assertThat(stmt.verified()).isTrue();
            assertThat(stmt.text()).contains("Active medications (2): Metformin 500 mg 1-0-1 after food; Telmisartan 40 mg OD");
            assertThat(stmt.text()).contains(ClinicalQuestionRouter.DRUG_CLASS_DISCLAIMER);
            assertThat(stmt.text()).doesNotContain("Aspirin");
            assertThat(stmt.text().toLowerCase()).doesNotContain("yes,", "no,", "does not take", "is not taking");
            assertThat(stmt.sources()).extracting(SourceReference::resourceId).containsExactly("med-1", "med-2");
        }

        // Empty active medication list with drug-class question
        Optional<ClinicalQuestionRouter.RoutedAnswer> emptyMeds = router.tryRoute(
                "Does she take any blood thinners?",
                List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(emptyMeds).isPresent();
        assertThat(emptyMeds.get().statements().get(0).text())
                .isEqualTo("No active medications recorded. " + ClinicalQuestionRouter.DRUG_CLASS_DISCLAIMER);
        assertThat(emptyMeds.get().statements().get(0).verified()).isTrue();
    }

    @Test
    void routesMedicationsConditionsAndVisitsDirectlyFromDatabase() {
        List<Medication> meds = List.of(
                new Medication("med-1", patient, "active", "order", "1", "Metformin 500 mg", "1-0-1 after food", ts)
        );
        List<Condition> conds = List.of(
                new Condition("cond-1", patient, "44054006", "Type 2 diabetes mellitus", "active", "confirmed", ts, ts),
                new Condition("cond-2", patient, "1234", "Acute bronchitis", "resolved", "confirmed", ts, ts)
        );
        List<Encounter> encs = List.of(
                new Encounter("enc-2", patient, "finished", "AMB", Instant.parse("2026-11-18T09:00:00Z"), Instant.parse("2026-11-18T09:20:00Z")),
                new Encounter("enc-1", patient, "finished", "AMB", Instant.parse("2025-11-18T09:00:00Z"), Instant.parse("2025-11-18T09:20:00Z"))
        );

        Optional<ClinicalQuestionRouter.RoutedAnswer> medAnswer = router.tryRoute(
                "Which medicines is the patient on?", List.of(), conds, meds, encs, List.of());
        assertThat(medAnswer).isPresent();
        assertThat(medAnswer.get().category()).isEqualTo("medications");
        assertThat(medAnswer.get().statements().get(0).text()).isEqualTo("Active medications (1): Metformin 500 mg 1-0-1 after food");
        assertThat(medAnswer.get().statements().get(0).sources()).extracting(SourceReference::resourceId).containsExactly("med-1");

        Optional<ClinicalQuestionRouter.RoutedAnswer> condAnswer = router.tryRoute(
                "What are the patient's active diagnoses?", List.of(), conds, meds, encs, List.of());
        assertThat(condAnswer).isPresent();
        assertThat(condAnswer.get().category()).isEqualTo("conditions");
        assertThat(condAnswer.get().statements().get(0).text()).isEqualTo("Active conditions (1): Type 2 diabetes mellitus (onset 2026).");
        assertThat(condAnswer.get().statements().get(0).sources()).extracting(SourceReference::resourceId).containsExactly("cond-1");

        Optional<ClinicalQuestionRouter.RoutedAnswer> visitAnswer = router.tryRoute(
                "When was the last visit?", List.of(), conds, meds, encs, List.of());
        assertThat(visitAnswer).isPresent();
        assertThat(visitAnswer.get().category()).isEqualTo("visits");
        assertThat(visitAnswer.get().statements().get(0).text()).isEqualTo("Visits: 2 in total, most recent on 2026-11-18");
        assertThat(visitAnswer.get().statements().get(0).sources()).containsExactly(
                new SourceReference("Encounter", "enc-2", "2026-11-18"),
                AiSummaryStatementParser.RECORD_COUNTS_SOURCE
        );
    }

    @Test
    void doesNotHijackLabTestOrSpecificAbsentMedicineQuestions() {
        List<Observation> obs = List.of(
                new Observation("obs-1", patient, null, "final", "laboratory", "4548-4", "Hemoglobin A1c", "7.2", "%", ts)
        );
        List<Encounter> encs = List.of(new Encounter("enc-1", patient, "finished", "AMB", ts, ts));

        assertThat(router.tryRoute("What is the latest HbA1c and earlier values?", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
        assertThat(router.tryRoute("What was the HbA1c at the last visit?", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
        assertThat(router.tryRoute("Is the patient taking Warfarin?", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
    }
}
