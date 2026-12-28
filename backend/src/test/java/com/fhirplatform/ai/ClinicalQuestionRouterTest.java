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
    void routesSpecificMedicationQuestionsForRealOpdCases() {
        // Real case 1: opd-patient-1 "Is he taking Metformin?" -> "Yes: <exact medication line with dosage text>"
        List<Medication> opd1Meds = List.of(
                new Medication("opd1-med-1", patient, "active", "order", "1", "Metformin 500 mg Oral Tablet", "1-0-1 after food", ts),
                new Medication("opd1-med-2", patient, "active", "order", "2", "Telmisartan 40 mg Oral Tablet", "OD", ts),
                new Medication("opd1-med-3", patient, "active", "order", "3", "Atorvastatin 10 mg Oral Tablet", "0-0-1 at night", ts)
        );
        for (String q : List.of("Is he taking Metformin?", "on Metformin?", "prescribed Metformin?", "any Metformin?")) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> match = router.tryRoute(
                    q, List.of(), List.of(), opd1Meds, List.of(), List.of());
            assertThat(match).withFailMessage("Expected specific med routing for '%s'", q).isPresent();
            assertThat(match.get().category()).isEqualTo("specific_medication");
            SummaryStatement stmt = match.get().statements().get(0);
            assertThat(stmt.verified()).isTrue();
            assertThat(stmt.text()).isEqualTo("Yes: Metformin 500 mg Oral Tablet 1-0-1 after food");
            assertThat(stmt.sources()).extracting(SourceReference::resourceId).containsExactly("opd1-med-1");
        }

        // Real case 2: opd-patient-2 "Is the patient taking Warfarin?" -> not-listed sentence + full active medication list
        Patient opd2 = new Patient("opd-patient-2", "Kavitha", "Nallamothu", LocalDate.of(1981, 9, 22), "female");
        List<Medication> opd2Meds = List.of(
                new Medication("opd2-med-1", opd2, "active", "order", "1",
                        "Levothyroxine 50 mcg Oral Tablet", "once daily on empty stomach", ts)
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> warfarinRes = router.tryRoute(
                "Is the patient taking Warfarin?", List.of(), List.of(), opd2Meds, List.of(), List.of());
        assertThat(warfarinRes).isPresent();
        assertThat(warfarinRes.get().category()).isEqualTo("specific_medication");
        SummaryStatement warfarinStmt = warfarinRes.get().statements().get(0);
        assertThat(warfarinStmt.verified()).isTrue();
        assertThat(warfarinStmt.text()).isEqualTo(
                "Warfarin is not listed among the active medications. Active medications: Levothyroxine 50 mcg Oral Tablet once daily on empty stomach");
        assertThat(warfarinStmt.sources()).extracting(SourceReference::resourceId).containsExactly("opd2-med-1");

        // Real case 3: opd-patient-4 "Is the patient taking Insulin?" -> not-listed sentence + full active medication list
        Patient opd4 = new Patient("opd-patient-4", "Farhana", "Siddiqui", LocalDate.of(1991, 8, 12), "female");
        List<Medication> opd4Meds = List.of(
                new Medication("opd4-med-1", opd4, "active", "order", "1", "Salbutamol 100 mcg Inhaler", "SOS", ts),
                new Medication("opd4-med-2", opd4, "active", "order", "2", "Montelukast 10 mg Oral Tablet", "0-0-1", ts)
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> insulinRes = router.tryRoute(
                "Is the patient taking Insulin?", List.of(), List.of(), opd4Meds, List.of(), List.of());
        assertThat(insulinRes).isPresent();
        SummaryStatement insulinStmt = insulinRes.get().statements().get(0);
        assertThat(insulinStmt.verified()).isTrue();
        assertThat(insulinStmt.text()).isEqualTo(
                "Insulin is not listed among the active medications. Active medications: Salbutamol 100 mcg Inhaler SOS; Montelukast 10 mg Oral Tablet 0-0-1");
        assertThat(insulinStmt.sources()).extracting(SourceReference::resourceId).containsExactly("opd4-med-1", "opd4-med-2");

        // Patient with zero active medications
        Optional<ClinicalQuestionRouter.RoutedAnswer> noMedsRes = router.tryRoute(
                "Is the patient taking Clopidogrel?", List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(noMedsRes).isPresent();
        assertThat(noMedsRes.get().statements().get(0).text())
                .isEqualTo("Clopidogrel is not listed among the active medications. Active medications: None recorded");
        assertThat(noMedsRes.get().statements().get(0).verified()).isTrue();
    }

    @Test
    void routesNamedLabAndVitalQuestionsForRealOpdCasesAndMissingTests() {
        // Real case 4: opd-patient-6 "all Blood pressure readings" -> exactly 1 reading, no extra bullet
        Patient opd6 = new Patient("opd-patient-6", "Ananya", "Chintala", LocalDate.of(1989, 7, 20), "female");
        List<Observation> opd6Obs = List.of(
                new Observation("opd6-obs-bp-1", opd6, null, "final", "vital-signs", "85354-9",
                        "Blood pressure", "116/74", "mmHg", Instant.parse("2026-12-05T10:00:00Z")),
                new Observation("opd6-obs-pulse-1", opd6, null, "final", "vital-signs", "8867-4",
                        "Pulse", "74", "/min", Instant.parse("2026-12-05T10:00:00Z"))
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> opd6Bp = router.tryRoute(
                "all Blood pressure readings", List.of(), List.of(), List.of(), List.of(), opd6Obs);
        assertThat(opd6Bp).isPresent();
        assertThat(opd6Bp.get().category()).isEqualTo("lab_vital");
        assertThat(opd6Bp.get().statements()).hasSize(1);
        assertThat(opd6Bp.get().statements().get(0).text()).isEqualTo("116/74 mmHg on 2026-12-05");
        assertThat(opd6Bp.get().statements().get(0).verified()).isTrue();
        assertThat(opd6Bp.get().statements().get(0).sources())
                .containsExactly(new SourceReference("Observation", "opd6-obs-bp-1", "2026-12-05"));

        // Missing test on opd-patient-6 -> exact "Not in the record"
        Optional<ClinicalQuestionRouter.RoutedAnswer> opd6Missing = router.tryRoute(
                "What is the patient's HbA1c?", List.of(), List.of(), List.of(), List.of(), opd6Obs);
        assertThat(opd6Missing).isPresent();
        assertThat(opd6Missing.get().statements()).hasSize(1);
        assertThat(opd6Missing.get().statements().get(0).text()).isEqualTo("Not in the record");
        assertThat(opd6Missing.get().statements().get(0).verified()).isTrue();

        // Real case 5: opd-patient-7 "all Hemoglobin A1c readings" -> 4 readings newest first with exact tags
        Patient opd7 = new Patient("opd-patient-7", "Narasimha", "Gaddam", LocalDate.of(1964, 6, 15), "male");
        List<Observation> opd7Obs = List.of(
                new Observation("opd7-obs-25", opd7, null, "final", "laboratory", "4548-4",
                        "Hemoglobin A1c", "8.9", "%", Instant.parse("2025-03-05T09:15:00Z")),
                new Observation("opd7-obs-28", opd7, null, "final", "laboratory", "4548-4",
                        "Hemoglobin A1c", "8.4", "%", Instant.parse("2025-09-10T09:15:00Z")),
                new Observation("opd7-obs-31", opd7, null, "final", "laboratory", "4548-4",
                        "Hemoglobin A1c", "7.9", "%", Instant.parse("2026-03-18T09:15:00Z")),
                new Observation("opd7-obs-34", opd7, null, "final", "laboratory", "4548-4",
                        "Hemoglobin A1c", "7.5", "%", Instant.parse("2026-11-25T09:15:00Z"))
        );

        Optional<ClinicalQuestionRouter.RoutedAnswer> opd7AllA1c = router.tryRoute(
                "all Hemoglobin A1c readings", List.of(), List.of(), List.of(), List.of(), opd7Obs);
        assertThat(opd7AllA1c).isPresent();
        assertThat(opd7AllA1c.get().statements()).hasSize(4);
        assertThat(opd7AllA1c.get().statements()).extracting(SummaryStatement::text).containsExactly(
                "7.5 % on 2026-11-25",
                "7.9 % on 2026-03-18",
                "8.4 % on 2025-09-10",
                "8.9 % on 2025-03-05"
        );
        assertThat(opd7AllA1c.get().statements())
                .flatExtracting(SummaryStatement::sources)
                .extracting(SourceReference::resourceId)
                .containsExactly("opd7-obs-34", "opd7-obs-31", "opd7-obs-28", "opd7-obs-25");

        // "latest HbA1c" shows latest value AND lists earlier readings with tags
        Optional<ClinicalQuestionRouter.RoutedAnswer> opd7LatestA1c = router.tryRoute(
                "What is the latest HbA1c?", List.of(), List.of(), List.of(), List.of(), opd7Obs);
        assertThat(opd7LatestA1c).isPresent();
        assertThat(opd7LatestA1c.get().statements()).hasSize(4);
        assertThat(opd7LatestA1c.get().statements().get(0).text()).isEqualTo("Latest Hemoglobin A1c: 7.5 % on 2026-11-25");
        assertThat(opd7LatestA1c.get().statements().get(1).text()).isEqualTo("Earlier: 7.9 % on 2026-03-18");
        assertThat(opd7LatestA1c.get().statements().get(2).text()).isEqualTo("Earlier: 8.4 % on 2025-09-10");
        assertThat(opd7LatestA1c.get().statements().get(3).text()).isEqualTo("Earlier: 8.9 % on 2025-03-05");

        // "HbA1c trend" and "HbA1c history" also route in code
        assertThat(router.tryRoute("HbA1c trend", List.of(), List.of(), List.of(), List.of(), opd7Obs)).isPresent();
        assertThat(router.tryRoute("HbA1c history", List.of(), List.of(), List.of(), List.of(), opd7Obs)).isPresent();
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
        assertThat(visitAnswer.get().statements().get(0).text()).isEqualTo("2 visits in total, most recent on 2026-11-18");
        assertThat(visitAnswer.get().statements().get(0).sources()).containsExactly(
                new SourceReference("Encounter", "enc-2", "2026-11-18"),
                AiSummaryStatementParser.RECORD_COUNTS_SOURCE
        );
    }

    @Test
    void routesVisitCountQuestionsUsingTotalDatabaseCountAndLatestEncounter() {
        List<Encounter> twentySix = new java.util.ArrayList<>();
        Instant base = Instant.parse("2026-11-16T09:00:00Z");
        for (int i = 0; i < 26; i++) {
            Instant start = base.minusSeconds(i * 86400L * 14L);
            twentySix.add(new Encounter("opd7-enc-" + (26 - i), patient, "finished", "AMB", start, start.plusSeconds(1200)));
        }
        java.util.Collections.shuffle(twentySix);

        List<String> visitQueries = List.of(
                "How many times has he visited?",
                "How many times has the patient been seen?",
                "How many times has she come in?",
                "What is the number of visits?",
                "How often has he visited?",
                "Total visits"
        );
        for (String q : visitQueries) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> ans = router.tryRoute(
                    q, List.of(), List.of(), List.of(), twentySix, List.of());
            assertThat(ans).withFailMessage("Expected visit routing for '%s'", q).isPresent();
            assertThat(ans.get().category()).isEqualTo("visits");
            SummaryStatement stmt = ans.get().statements().get(0);
            assertThat(stmt.verified()).isTrue();
            assertThat(stmt.text()).isEqualTo("26 visits in total, most recent on 2026-11-16");
            assertThat(stmt.sources()).containsExactly(
                    new SourceReference("Encounter", "opd7-enc-26", "2026-11-16"),
                    AiSummaryStatementParser.RECORD_COUNTS_SOURCE
            );
        }

        // Singular 1 visit
        Optional<ClinicalQuestionRouter.RoutedAnswer> single = router.tryRoute(
                "How many times has she come in?", List.of(), List.of(), List.of(),
                List.of(new Encounter("enc-1", patient, "finished", "AMB", Instant.parse("2026-12-05T10:00:00Z"), Instant.parse("2026-12-05T10:20:00Z"))),
                List.of());
        assertThat(single).isPresent();
        assertThat(single.get().statements().get(0).text()).isEqualTo("1 visit in total, most recent on 2026-12-05");

        // Zero visits
        Optional<ClinicalQuestionRouter.RoutedAnswer> none = router.tryRoute(
                "Total visits", List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(none).isPresent();
        assertThat(none.get().statements().get(0).text()).isEqualTo("No visits recorded");
    }

    @Test
    void routesMedicineForConditionQuestionsAndHardensSpecificMedicineParsingWithCapitalization() {
        List<Medication> opd3Meds = List.of(
                new Medication("opd3-med-1", patient, "active", "order", "1", "Amlodipine 5 mg Oral Tablet", "OD", ts),
                new Medication("opd3-med-2", patient, "active", "order", "2", "Rosuvastatin 10 mg Oral Tablet", "0-0-1 at night", ts)
        );
        List<Observation> bpObs = List.of(
                new Observation("opd3-obs-bp-3", patient, null, "final", "vital-signs", "85354-9", "Blood pressure", "132/84", "mmHg", ts)
        );

        // Indication / "medicine for condition" questions return full list + disclaimer (never None recorded, never hijacked by lab BP)
        List<String> indicationQuestions = List.of(
                "Is he taking any medicine for blood pressure?",
                "any medicine for blood pressure",
                "is he treated for diabetes",
                "tablet for thyroid"
        );
        for (String q : indicationQuestions) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> res = router.tryRoute(
                    q, List.of(), List.of(), opd3Meds, List.of(), bpObs);
            assertThat(res).withFailMessage("Expected indication routing for '%s'", q).isPresent();
            assertThat(res.get().category()).isEqualTo("medication_indication");
            SummaryStatement stmt = res.get().statements().get(0);
            assertThat(stmt.verified()).isTrue();
            assertThat(stmt.text()).contains("Amlodipine 5 mg Oral Tablet OD");
            assertThat(stmt.text()).contains("Rosuvastatin 10 mg Oral Tablet 0-0-1 at night");
            assertThat(stmt.text()).contains(ClinicalQuestionRouter.MEDICATION_INDICATION_DISCLAIMER);
            assertThat(stmt.text()).doesNotContain("None recorded");
            assertThat(stmt.sources()).extracting(SourceReference::resourceId)
                    .containsExactly("opd3-med-1", "opd3-med-2");
        }

        // Lowercase drug query is capitalized on output and lists all active meds
        List<Medication> opd1Meds = List.of(
                new Medication("opd1-med-1", patient, "active", "order", "1", "Metformin 500 mg Oral Tablet", "1-0-1 after food", ts),
                new Medication("opd1-med-2", patient, "active", "order", "2", "Telmisartan 40 mg Oral Tablet", "OD", ts),
                new Medication("opd1-med-3", patient, "active", "order", "3", "Atorvastatin 10 mg Oral Tablet", "0-0-1 at night", ts)
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> aspirin = router.tryRoute(
                "does he take aspirin?", List.of(), List.of(), opd1Meds, List.of(), List.of());
        assertThat(aspirin).isPresent();
        assertThat(aspirin.get().category()).isEqualTo("specific_medication");
        assertThat(aspirin.get().statements().get(0).text())
                .startsWith("Aspirin is not listed among the active medications. Active medications:")
                .contains("Metformin 500 mg Oral Tablet 1-0-1 after food",
                        "Telmisartan 40 mg Oral Tablet OD",
                        "Atorvastatin 10 mg Oral Tablet 0-0-1 at night")
                .doesNotContain("None recorded");
        assertThat(aspirin.get().statements().get(0).sources()).hasSize(3);

        // "Is he on metformin?" matches case-insensitively with dosage
        Optional<ClinicalQuestionRouter.RoutedAnswer> metformin = router.tryRoute(
                "Is he on metformin?", List.of(), List.of(), opd1Meds, List.of(), List.of());
        assertThat(metformin).isPresent();
        assertThat(metformin.get().statements().get(0).text())
                .isEqualTo("Yes: Metformin 500 mg Oral Tablet 1-0-1 after food");

        // Rejected specific-medication candidates (for/to/with/about/against/that/which/any, embedded "?", >3 words, generic words)
        List<String> rejectedSpecificCandidates = List.of(
                "Is he taking for pain?",
                "Is he taking to sleep?",
                "Is he taking with meals?",
                "Is he taking about two doses?",
                "Is he taking against infection?",
                "Is he taking that blue pill?",
                "Is he taking which capsule?",
                "Is he taking any metformin?",
                "Is he taking aspirin? What about warfarin?",
                "Is he taking one two three four?",
                "Is he taking anything?",
                "Is he taking drug?",
                "Is he taking tablet?",
                "Is he taking pill?"
        );
        for (String q : rejectedSpecificCandidates) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> res = router.tryRoute(
                    q, List.of(), List.of(), opd1Meds, List.of(), List.of());
            if (res.isPresent()) {
                assertThat(res.get().category())
                        .withFailMessage("Question '%s' must NOT match specific_medication", q)
                        .isNotEqualTo("specific_medication");
            }
        }
    }

    @Test
    void routesOutOfScopeTopicsToExactScopeMessageAndHandlesTrendDirectionAndWeightQuestions() {
        List<String> outOfScopeQuestions = List.of(
                "Does she smoke?",
                "Does he use tobacco?",
                "Does he drink alcohol?",
                "Is there any family history of diabetes?",
                "Has she had a flu vaccination?",
                "What is his immunization status?",
                "Has he had any surgery or procedures?",
                "What is her occupation?",
                "What is his diet like?",
                "Does he exercise regularly?",
                "Is she pregnant?"
        );
        for (String q : outOfScopeQuestions) {
            Optional<ClinicalQuestionRouter.RoutedAnswer> res = router.tryRoute(
                    q, List.of(), List.of(), List.of(), List.of(), List.of());
            assertThat(res).withFailMessage("Expected out-of-scope routing for '%s'", q).isPresent();
            assertThat(res.get().category()).isEqualTo("out_of_scope");
            assertThat(res.get().statements()).hasSize(1);
            assertThat(res.get().statements().get(0).verified()).isTrue();
            assertThat(res.get().statements().get(0).sources()).isEmpty();
            assertThat(res.get().statements().get(0).text())
                    .isEqualTo("Not in the record. This app reads visits, lab results and vitals, medicines, diagnoses, allergies and appointments.");
        }

        // Direction question ("Is his creatinine getting worse?") returns readings only with zero worse/better wording
        List<Observation> crObs = List.of(
                new Observation("opd5-obs-cr-1", patient, null, "final", "laboratory", "2160-0", "Serum Creatinine", "1.55", "mg/dL", Instant.parse("2025-05-12T09:05:00Z")),
                new Observation("opd5-obs-cr-2", patient, null, "final", "laboratory", "2160-0", "Serum Creatinine", "1.68", "mg/dL", Instant.parse("2025-11-08T09:35:00Z")),
                new Observation("opd5-obs-cr-3", patient, null, "final", "laboratory", "2160-0", "Serum Creatinine", "1.74", "mg/dL", Instant.parse("2026-05-16T09:20:00Z")),
                new Observation("opd5-obs-cr-4", patient, null, "final", "laboratory", "2160-0", "Serum Creatinine", "1.82", "mg/dL", Instant.parse("2026-11-12T09:05:00Z"))
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> crWorse = router.tryRoute(
                "Is his creatinine getting worse?", List.of(), List.of(), List.of(), List.of(), crObs);
        assertThat(crWorse).isPresent();
        assertThat(crWorse.get().category()).isEqualTo("lab_vital");
        assertThat(crWorse.get().statements()).hasSize(4);
        assertThat(crWorse.get().statements()).extracting(SummaryStatement::text).containsExactly(
                "1.82 mg/dL on 2026-11-12",
                "1.74 mg/dL on 2026-05-16",
                "1.68 mg/dL on 2025-11-08",
                "1.55 mg/dL on 2025-05-12"
        );
        assertThat(crWorse.get().summaryText().toLowerCase())
                .doesNotContain("worse", "better", "worsening", "improving", "high", "low", "normal", "elevated");

        // Weight question ("What was his weight last time?")
        List<Observation> wtObs = List.of(
                new Observation("opd7-obs-38", patient, null, "final", "vital-signs", "29463-7", "Body Weight", "80.2", "kg", Instant.parse("2026-12-12T09:12:00Z"))
        );
        Optional<ClinicalQuestionRouter.RoutedAnswer> weightRes = router.tryRoute(
                "What was his weight last time?", List.of(), List.of(), List.of(), List.of(), wtObs);
        assertThat(weightRes).isPresent();
        assertThat(weightRes.get().statements()).hasSize(1);
        assertThat(weightRes.get().statements().get(0).text()).isEqualTo("Latest Body Weight: 80.2 kg on 2026-12-12");
    }

    @Test
    void sortsAllergyAnswersByCriticalityHighFirstThenNewestRecordedDate() {
        Allergy sulfamethoxazole = new Allergy("opd8-alg-2", patient, "10180", "Sulfamethoxazole", "active", "low",
                "Skin rash", Instant.parse("2025-02-05T10:20:00Z"));
        Allergy diclofenac = new Allergy("opd8-alg-3", patient, "3355", "Diclofenac", "active", "low",
                "Gastric irritation", Instant.parse("2025-08-10T11:20:00Z"));
        Allergy penicillin = new Allergy("opd8-alg-1", patient, "7980", "Penicillin", "active", "high",
                "Anaphylaxis and facial swelling", Instant.parse("2025-02-05T10:20:00Z"));

        Optional<ClinicalQuestionRouter.RoutedAnswer> res = router.tryRoute(
                "What are all her allergies?",
                List.of(diclofenac, sulfamethoxazole, penicillin),
                List.of(), List.of(), List.of(), List.of());

        assertThat(res).isPresent();
        assertThat(res.get().category()).isEqualTo("allergies");
        assertThat(res.get().statements()).hasSize(3);
        assertThat(res.get().statements().get(0).text()).startsWith("Allergy to Penicillin (high criticality)");
        assertThat(res.get().statements().get(1).text()).startsWith("Allergy to Diclofenac (low criticality)");
        assertThat(res.get().statements().get(2).text()).startsWith("Allergy to Sulfamethoxazole (low criticality)");
    }

    @Test
    void leavesOpenEndedAndSurveyQuestionsForTheLlm() {
        List<Observation> obs = List.of(
                new Observation("obs-1", patient, null, "final", "laboratory", "4548-4", "Hemoglobin A1c", "7.2", "%", ts)
        );
        List<Encounter> encs = List.of(new Encounter("enc-1", patient, "finished", "AMB", ts, ts));

        assertThat(router.tryRoute("Summarize the patient's clinical progress and care priorities.", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
        assertThat(router.tryRoute("What did the PRAPARE survey report?", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
        assertThat(router.tryRoute("Explain the patient's HbA1c and kidney function together.", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
        assertThat(router.tryRoute("What happened on 2026-05-12?", List.of(), List.of(), List.of(), encs, obs))
                .isEmpty();
    }
}
