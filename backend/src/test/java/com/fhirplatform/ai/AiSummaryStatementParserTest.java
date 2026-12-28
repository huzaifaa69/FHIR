package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.SummaryStatement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiSummaryStatementParserTest {

    private final AiSummaryStatementParser parser = new AiSummaryStatementParser();

    @Test
    void parsesBulletStatementsAndMapsOnlyAuthoritativeSources() {
        List<SourceReference> allowed = List.of(
                new SourceReference("Observation", "mock-obs-1", "2024-05-01"),
                new SourceReference("MedicationRequest", "mock-med-1", "2024-05-02")
        );

        String raw = """
                - Systolic blood pressure was 120 mmHg [Observation/mock-obs-1 | 2024-05-01].
                - Prescribed Lisinopril 10 mg [MedicationRequest/mock-med-1] [Observation/fake-999].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).text()).isEqualTo("Systolic blood pressure was 120 mmHg.");
        assertThat(result.get(0).sources()).containsExactly(allowed.get(0));
        assertThat(result.get(0).verified()).isTrue();

        assertThat(result.get(1).text()).isEqualTo("Prescribed Lisinopril 10 mg.");
        assertThat(result.get(1).sources()).containsExactly(allowed.get(1));
        assertThat(result.get(1).verified()).isTrue();
    }

    @Test
    void marksUncitedOrHallucinatedCitationStatementsAsUnverified() {
        List<SourceReference> allowed = List.of(
                new SourceReference("Observation", "mock-obs-1", "2024-05-01")
        );

        String raw = """
                - Patient appears stable overall.
                - History of asthma noted [Encounter/hallucinated-id].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).text()).isEqualTo("Patient appears stable overall.");
        assertThat(result.get(0).sources()).isEmpty();
        assertThat(result.get(0).verified()).isFalse();

        assertThat(result.get(1).text()).isEqualTo("History of asthma noted.");
        assertThat(result.get(1).sources()).isEmpty();
        assertThat(result.get(1).verified()).isFalse();
    }

    @Test
    void normalizesUncitedMissingInfoAndBlankToVerifiedNotInTheRecord() {
        List<SourceReference> allowed = List.of(new SourceReference("Patient", "mock-patient-1", "1970-01-01"));

        List<SummaryStatement> blank = parser.parse("   ", allowed);
        assertThat(blank).hasSize(1);
        assertThat(blank.get(0).text()).isEqualTo("Not in the record");
        assertThat(blank.get(0).sources()).isEmpty();
        assertThat(blank.get(0).verified()).isTrue();

        List<SummaryStatement> cannotFind = parser.parse(
                "- The available patient records do not contain enough information to answer this request.\n"
                        + "- I cannot find any allergy history.",
                allowed);
        assertThat(cannotFind).hasSize(2);
        assertThat(cannotFind).allSatisfy(s -> {
            assertThat(s.text()).isEqualTo("Not in the record");
            assertThat(s.sources()).isEmpty();
            assertThat(s.verified()).isTrue();
        });
    }

    @Test
    void keepsLineWithValidCitationEvenWhenItContainsMissingInfoPhrase() {
        SourceReference encRef = new SourceReference("Encounter", "mock-encounter-1", "2024-05-01");
        List<SourceReference> allowed = List.of(encRef);

        List<SummaryStatement> result = parser.parse(
                "- No record of allergies. Hypertension noted [Encounter/mock-encounter-1]",
                allowed);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).text()).isEqualTo("No record of allergies. Hypertension noted");
        assertThat(result.get(0).sources()).containsExactly(encRef);
        assertThat(result.get(0).verified()).isTrue();
    }

    @Test
    void dropsPreambleAndHeaderOnlyLines() {
        SourceReference obsRef = new SourceReference("Observation", "obs-1", "2026-05-26");
        List<SourceReference> allowed = List.of(obsRef);

        String raw = """
                Here is a concise summary of the patient's clinical records with citations:
                ### Laboratory Results
                **Medications:**
                The patient's laboratory results from May 26, 2026, show the following values:
                - Glucose was 95 mg/dL [Observation/obs-1 | 2026-05-26].
                The patient has been prescribed the following medications:
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).text()).isEqualTo("Glucose was 95 mg/dL.");
        assertThat(result.get(0).sources()).containsExactly(obsRef);
        assertThat(result.get(0).verified()).isTrue();
    }

    @Test
    void cleansDanglingCommasConjunctionsAndDropsEmptyContent() {
        SourceReference enc1 = new SourceReference("Encounter", "enc-1", "2026-05-01");
        SourceReference enc2 = new SourceReference("Encounter", "enc-2", "2026-05-02");
        SourceReference oct1 = new SourceReference("Observation", "oct-1", "2026-09-30");
        SourceReference oct2 = new SourceReference("Observation", "oct-2", "2026-09-30");
        List<SourceReference> allowed = List.of(enc1, enc2, oct1, oct2);

        String raw = """
                - The patient has had encounters,,,,,,,,,,,,,,,,,,,. [Encounter/enc-1]
                - The patient has had encounters and. [Encounter/enc-1] [Encounter/enc-2]
                - The patient's retina is normal by OCT imaging in both eyes and. [Observation/oct-1] [Observation/oct-2]
                - The patient had visits [Encounter/enc-1], [Encounter/enc-2],
                - [Encounter/enc-1], [Encounter/enc-2], and [Observation/oct-1].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(4);
        assertThat(result.get(0).text()).isEqualTo("The patient has had encounters.");
        assertThat(result.get(0).verified()).isTrue();

        assertThat(result.get(1).text()).isEqualTo("The patient has had encounters.");
        assertThat(result.get(1).sources()).containsExactly(enc1, enc2);

        assertThat(result.get(2).text()).isEqualTo("The patient's retina is normal by OCT imaging in both eyes.");
        assertThat(result.get(2).sources()).containsExactly(oct1, oct2);

        assertThat(result.get(3).text()).isEqualTo("The patient had visits");
        assertThat(result.get(3).sources()).containsExactly(enc1, enc2);
    }

    @Test
    void treatsRecordCountsTagAsValidVerifiedSystemSource() {
        SourceReference enc1 = new SourceReference("Encounter", "enc-1", "2026-05-01");
        List<SourceReference> allowed = List.of(enc1);

        String raw = """
                - The patient has had 20 shown encounters of 35 total [RECORD COUNTS].
                - Total observations shown: 20 of 261: [record counts].
                - Most recent ambulatory visit on 2026-05-01 among 35 total encounters [Encounter/enc-1] [RECORD COUNTS].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(3);

        assertThat(result.get(0).text()).isEqualTo("The patient has had 20 shown encounters of 35 total.");
        assertThat(result.get(0).verified()).isTrue();
        assertThat(result.get(0).sources()).containsExactly(AiSummaryStatementParser.RECORD_COUNTS_SOURCE);

        assertThat(result.get(1).text()).isEqualTo("Total observations shown: 20 of 261.");
        assertThat(result.get(1).verified()).isTrue();
        assertThat(result.get(1).sources()).containsExactly(AiSummaryStatementParser.RECORD_COUNTS_SOURCE);

        assertThat(result.get(2).text()).isEqualTo("Most recent ambulatory visit on 2026-05-01 among 35 total encounters.");
        assertThat(result.get(2).verified()).isTrue();
        assertThat(result.get(2).sources()).containsExactly(enc1, AiSummaryStatementParser.RECORD_COUNTS_SOURCE);
    }

    @Test
    void cleansColonArtifactsLeftAfterCitationStripping() {
        SourceReference hrObs = new SourceReference("Observation", "7269", "2026-05-01");
        SourceReference surveyObs = new SourceReference("Observation", "7280", "2026-05-01");
        List<SourceReference> allowed = List.of(hrObs, surveyObs);

        String raw = """
                - The patient's heart rate is 76 /min: [Observation/7269].
                - The patient's heart rate is 76 /min: [Observation/7269]
                - Heart rate 76 /min:. [Observation/7269]
                - Heart rate 76 /min: . [Observation/7269]
                - Are you a refugee: No [Observation/7280].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(5);
        assertThat(result.get(0).text()).isEqualTo("The patient's heart rate is 76 /min.");
        assertThat(result.get(0).sources()).containsExactly(hrObs);
        assertThat(result.get(0).verified()).isTrue();

        assertThat(result.get(1).text()).isEqualTo("The patient's heart rate is 76 /min");
        assertThat(result.get(1).sources()).containsExactly(hrObs);
        assertThat(result.get(1).verified()).isTrue();

        assertThat(result.get(2).text()).isEqualTo("Heart rate 76 /min.");
        assertThat(result.get(3).text()).isEqualTo("Heart rate 76 /min.");
        assertThat(result.get(4).text()).isEqualTo("Are you a refugee: No.");
    }

    @Test
    void parsesConditionAndAllergyIntoleranceTagsAndStripsHallucinatedOnes() {
        SourceReference allergyRef = new SourceReference("AllergyIntolerance", "mock-allergy-1", "2020-05-12");
        SourceReference condRef = new SourceReference("Condition", "mock-condition-1", "2021-03-10");
        List<SourceReference> allowed = List.of(allergyRef, condRef);

        String raw = """
                - Allergic to Penicillin with hives (severe) [AllergyIntolerance/mock-allergy-1 | 2020-05-12].
                - Active condition: Essential hypertension [Condition/mock-condition-1 | 2021-03-10].
                - Alleged peanut allergy [AllergyIntolerance/fake-999].
                - Alleged asthma [Condition/fake-888].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(4);

        assertThat(result.get(0).text()).isEqualTo("Allergic to Penicillin with hives (severe).");
        assertThat(result.get(0).sources()).containsExactly(allergyRef);
        assertThat(result.get(0).verified()).isTrue();

        assertThat(result.get(1).text()).isEqualTo("Active condition: Essential hypertension.");
        assertThat(result.get(1).sources()).containsExactly(condRef);
        assertThat(result.get(1).verified()).isTrue();

        assertThat(result.get(2).text()).isEqualTo("Alleged peanut allergy.");
        assertThat(result.get(2).sources()).isEmpty();
        assertThat(result.get(2).verified()).isFalse();

        assertThat(result.get(3).text()).isEqualTo("Alleged asthma.");
        assertThat(result.get(3).sources()).isEmpty();
        assertThat(result.get(3).verified()).isFalse();
    }

    @Test
    void verifiesNoAllergyInformationRecordedOnlyWhenNoAllergySourcesExist() {
        SourceReference condRef = new SourceReference("Condition", "cond-1", "2024-01-01");
        List<SummaryStatement> withoutAllergies = parser.parse("- No allergy information recorded.", List.of(condRef));
        assertThat(withoutAllergies).hasSize(1);
        assertThat(withoutAllergies.get(0).text()).isEqualTo("No allergy information recorded");
        assertThat(withoutAllergies.get(0).verified()).isTrue();

        SourceReference allergyRef = new SourceReference("AllergyIntolerance", "alg-1", "2024-01-01");
        List<SummaryStatement> withAllergies = parser.parse("- No allergy information recorded.", List.of(allergyRef));
        assertThat(withAllergies).hasSize(1);
        assertThat(withAllergies.get(0).verified()).isFalse();
    }

    @Test
    void setsAiOriginCapsAtMaxOneStatementAndRemovesPipes() {
        SourceReference pat = new SourceReference("Patient", "p-1", "1961-11-03");
        SourceReference enc1 = new SourceReference("Encounter", "enc-1", "2026-11-12");
        List<SourceReference> allowed = List.of(pat, enc1);

        String raw = """
                - 65-year-old male | 4 visits on record [Patient/p-1] [RECORD COUNTS].
                - Second extra statement that must be dropped [Encounter/enc-1 | 2026-11-12].
                - Third extra statement that must be dropped [Encounter/enc-1 | 2026-11-12].
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed, AiSummaryStatementParser.DEFAULT_MAX_AI_STATEMENTS);

        assertThat(AiSummaryStatementParser.DEFAULT_MAX_AI_STATEMENTS).isEqualTo(1);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).origin()).isEqualTo(SummaryStatement.ORIGIN_AI);
        assertThat(result.get(0).verified()).isTrue();
        assertThat(result.get(0).text()).isEqualTo("65-year-old male, 4 visits on record.");
        assertThat(result.get(0).text()).doesNotContain("|");
    }

    @Test
    void marksCitedAiStatementUnverifiedWhenContainingDisallowedWording() {
        SourceReference pat = new SourceReference("Patient", "p-1", "1961-11-03");
        SourceReference cond = new SourceReference("Condition", "c-1", "2025-05-12");
        List<SourceReference> allowed = List.of(pat, cond);

        // Clean intro statement stays verified = true
        List<SummaryStatement> clean = parser.parse(
                "- 65-year-old male with Type 2 diabetes mellitus and 4 visits [Patient/p-1] [Condition/c-1] [RECORD COUNTS].",
                allowed,
                AiSummaryStatementParser.DEFAULT_MAX_AI_STATEMENTS);
        assertThat(clean).hasSize(1);
        assertThat(clean.get(0).verified()).isTrue();

        // Every one of the 14 forbidden terms must flip verified to false even with valid citations
        List<String> disallowedTerms = List.of(
                "first time", "previous visit", "since", "improved", "worsened",
                "increased", "decreased", "normal", "abnormal", "high",
                "low", "elevated", "better", "worse"
        );
        for (String term : disallowedTerms) {
            String raw = "- 65-year-old male with condition noted as " + term + " [Patient/p-1] [Condition/c-1].";
            List<SummaryStatement> parsed = parser.parse(raw, allowed, AiSummaryStatementParser.DEFAULT_MAX_AI_STATEMENTS);
            assertThat(parsed)
                    .withFailMessage("Expected 1 statement for forbidden term '%s'", term)
                    .hasSize(1);
            assertThat(parsed.get(0).verified())
                    .withFailMessage("Expected verified=false when AI statement contains '%s'", term)
                    .isFalse();
            assertThat(parsed.get(0).origin()).isEqualTo(SummaryStatement.ORIGIN_AI);
        }
    }

    @Test
    void cleansSpaceBeforeClosingParenthesisPeriodAndSimilarPunctuationArtifacts() {
        SourceReference egfr1 = new SourceReference("Observation", "egfr-1", "2025-11-08");
        SourceReference egfr2 = new SourceReference("Observation", "egfr-2", "2026-05-16");
        SourceReference egfr3 = new SourceReference("Observation", "egfr-3", "2026-11-12");
        SourceReference enc1 = new SourceReference("Encounter", "enc-1", "2026-11-12");
        List<SourceReference> allowed = List.of(egfr1, egfr2, egfr3, enc1);

        String raw = """
                - eGFR 38 mL/min on 2026-11-12 (earlier: 42 on 2026-05-16, 44 on 2025-11-08 ). [Observation/egfr-3]
                - eGFR 38 mL/min on 2026-11-12 [Observation/egfr-3] (earlier: 42 on 2026-05-16 [Observation/egfr-2], 44 on 2025-11-08 [Observation/egfr-1]).
                - Value ( 42 on 2026-05-16, ) . [Observation/egfr-2].
                - Outpatient visit logged ([Encounter/enc-1]).
                """;

        List<SummaryStatement> result = parser.parse(raw, allowed);

        assertThat(result).hasSize(4);
        assertThat(result.get(0).text())
                .isEqualTo("eGFR 38 mL/min on 2026-11-12 (earlier: 42 on 2026-05-16, 44 on 2025-11-08).");
        assertThat(result.get(1).text())
                .isEqualTo("eGFR 38 mL/min on 2026-11-12 (earlier: 42 on 2026-05-16, 44 on 2025-11-08).");
        assertThat(result.get(1).sources()).containsExactly(egfr3, egfr2, egfr1);
        assertThat(result.get(2).text()).isEqualTo("Value (42 on 2026-05-16).");
        assertThat(result.get(3).text()).isEqualTo("Outpatient visit logged.");
    }

    @Test
    void parseOverviewAttachesPatientAndMatchingConditionSourcesDeterministically() {
        SourceReference patRef = new SourceReference("Patient", "opd-patient-5", "1961-11-03");
        SourceReference ckdRef = new SourceReference("Condition", "opd5-cond-1", "2025-05-12");
        SourceReference dmRef = new SourceReference("Condition", "opd5-cond-2", "2025-05-12");
        SourceReference htnRef = new SourceReference("Condition", "opd5-cond-3", "2025-05-12");

        PatientContext.OverviewMetadata meta = new PatientContext.OverviewMetadata(
                patRef,
                "Venkateshwarlu",
                "Bollam",
                65,
                List.of(
                        new PatientContext.ActiveConditionInfo("Chronic kidney disease stage 3", ckdRef),
                        new PatientContext.ActiveConditionInfo("Type 2 diabetes mellitus", dmRef),
                        new PatientContext.ActiveConditionInfo("Essential hypertension", htnRef)
                )
        );

        // Even with NO citations from the model, Patient + matched Conditions are attached by code
        // and embedded numbers in "stage 3" / "Type 2" plus "65-year-old" do NOT trigger false positives
        List<SummaryStatement> result = parser.parseOverview(
                "- A 65-year-old male with Chronic kidney disease stage 3 and Type 2 diabetes mellitus.\n- Extra second line ignored.",
                meta);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).origin()).isEqualTo(SummaryStatement.ORIGIN_AI);
        assertThat(result.get(0).verified()).isTrue();
        assertThat(result.get(0).text())
                .isEqualTo("A 65-year-old male with Chronic kidney disease stage 3 and Type 2 diabetes mellitus.");
        assertThat(result.get(0).sources()).containsExactly(patRef, ckdRef, dmRef);
        assertThat(result.get(0).sources()).doesNotContain(htnRef);
    }

    @Test
    void parseOverviewSafetyNetFlagsRealFailuresNamesExtraNumbersAndAllDisallowedWords() {
        SourceReference pat7 = new SourceReference("Patient", "opd-patient-7", "1964-06-15");
        SourceReference dm7 = new SourceReference("Condition", "opd7-cond-1", "2025-01-10");
        SourceReference htn7 = new SourceReference("Condition", "opd7-cond-2", "2025-01-10");
        PatientContext.OverviewMetadata meta7 = new PatientContext.OverviewMetadata(
                pat7,
                "Narasimha",
                "Gaddam",
                62,
                List.of(
                        new PatientContext.ActiveConditionInfo("Type 2 diabetes mellitus", dm7),
                        new PatientContext.ActiveConditionInfo("Essential hypertension", htn7)
                )
        );

        // Real failure 1 from v1 evaluation: "with 20 visits in the past year"
        List<SummaryStatement> fail1 = parser.parseOverview(
                "The patient, a 62-year-old male, has been diagnosed with Type 2 diabetes mellitus and Essential hypertension, with 20 visits in the past year.",
                meta7);
        assertThat(fail1).hasSize(1);
        assertThat(fail1.get(0).verified()).isFalse();
        assertThat(fail1.get(0).sources()).containsExactly(pat7, dm7, htn7);

        // Real failure 2 from v1 evaluation: "which is her first visit"
        SourceReference pat6 = new SourceReference("Patient", "opd-patient-6", "1989-07-20");
        PatientContext.OverviewMetadata meta6 = new PatientContext.OverviewMetadata(
                pat6, "Ananya", "Chintala", 37, List.of());
        List<SummaryStatement> fail2 = parser.parseOverview(
                "A 37-year-old female patient with no active conditions has been seen for an outpatient visit, which is her first visit.",
                meta6);
        assertThat(fail2).hasSize(1);
        assertThat(fail2.get(0).verified()).isFalse();
        assertThat(fail2.get(0).sources()).containsExactly(pat6);

        // Patient first name or surname -> verified=false
        assertThat(parser.parseOverview("A 62-year-old male, Narasimha, with Essential hypertension.", meta7)
                .get(0).verified()).isFalse();
        assertThat(parser.parseOverview("A 62-year-old male named Gaddam with Essential hypertension.", meta7)
                .get(0).verified()).isFalse();

        // Any number other than patient's age (outside verbatim matched condition names) -> verified=false
        assertThat(parser.parseOverview("A 62-year-old male with 5 medications and Essential hypertension.", meta7)
                .get(0).verified()).isFalse();
        assertThat(parser.parseOverview("A 55-year-old male with Essential hypertension.", meta7)
                .get(0).verified()).isFalse();

        // Every one of the 19 disallowed words -> verified=false
        List<String> disallowedWords = List.of(
                "first", "previous", "since", "past", "recent", "currently", "year", "month",
                "improved", "worsened", "increased", "decreased",
                "normal", "abnormal", "high", "low", "elevated", "better", "worse"
        );
        for (String word : disallowedWords) {
            String sentence = "A 62-year-old male with Essential hypertension noted " + word + ".";
            List<SummaryStatement> parsed = parser.parseOverview(sentence, meta7);
            assertThat(parsed).hasSize(1);
            assertThat(parsed.get(0).verified())
                    .withFailMessage("Expected verified=false when overview contains '%s'", word)
                    .isFalse();
        }
    }

    @Test
    void stripsUnknownBracketTagsAndNormalizesRealMissingInfoFailures() {
        SourceReference condRef = new SourceReference("Condition", "opd2-cond-1", "2025-02-10");
        List<SourceReference> noAllergySources = List.of(condRef);

        // Real failure 1: "No allergy information recorded. [Allergies]" -> strips [Allergies], verified=true
        List<SummaryStatement> algResult = parser.parse("No allergy information recorded. [Allergies]", noAllergySources);
        assertThat(algResult).hasSize(1);
        assertThat(algResult.get(0).text()).isEqualTo("No allergy information recorded");
        assertThat(algResult.get(0).verified()).isTrue();
        assertThat(algResult.get(0).sources()).isEmpty();

        // Unknown [Records] tag stripped cleanly
        List<SummaryStatement> recTagResult = parser.parse("Not in the record [Records].", noAllergySources);
        assertThat(recTagResult).hasSize(1);
        assertThat(recTagResult.get(0).text()).isEqualTo("Not in the record");
        assertThat(recTagResult.get(0).verified()).isTrue();

        // Real failure 2: "No information about blood thinners in the record." -> normalized to "Not in the record"
        List<SummaryStatement> bloodThinnerResult = parser.parse(
                "No information about blood thinners in the record.", noAllergySources);
        assertThat(bloodThinnerResult).hasSize(1);
        assertThat(bloodThinnerResult.get(0).text()).isEqualTo("Not in the record");
        assertThat(bloodThinnerResult.get(0).verified()).isTrue();

        // All required uncited missing-info phrases normalize to exact "Not in the record"
        List<String> missingPhrases = List.of(
                "There is no information about TSH.",
                "There is no mention of Warfarin.",
                "HbA1c is not mentioned.",
                "Vitamin D was not found.",
                "Insulin is not listed.",
                "TSH results are not available.",
                "There is no data on PSA."
        );
        for (String phrase : missingPhrases) {
            List<SummaryStatement> parsed = parser.parse("- " + phrase, noAllergySources);
            assertThat(parsed)
                    .withFailMessage("Expected 1 normalized statement for '%s'", phrase)
                    .hasSize(1);
            assertThat(parsed.get(0).text())
                    .withFailMessage("Expected 'Not in the record' for '%s'", phrase)
                    .isEqualTo("Not in the record");
            assertThat(parsed.get(0).verified()).isTrue();
        }
    }

    @Test
    void removesNotInTheRecordBesideRealStatementAndFlagsBareYesNoWithNote() {
        SourceReference bpRef = new SourceReference("Observation", "opd6-obs-bp-1", "2026-12-05");
        List<SourceReference> allowed = List.of(bpRef);

        // Real statement + spurious "Not in the record" -> drops "Not in the record"
        List<SummaryStatement> mixed = parser.parse(
                "- 116/74 mmHg on 2026-12-05 [Observation/opd6-obs-bp-1 | 2026-12-05]\n- Not in the record",
                allowed);
        assertThat(mixed).hasSize(1);
        assertThat(mixed.get(0).text()).isEqualTo("116/74 mmHg on 2026-12-05");
        assertThat(mixed.get(0).verified()).isTrue();
        assertThat(mixed.get(0).sources()).containsExactly(bpRef);

        // Bare "No" or "Yes" with no source tag -> verified=false + explicit clinician warning note
        for (String bare : List.of("No", "No.", "Yes", "Yes!")) {
            List<SummaryStatement> parsed = parser.parse("- " + bare, allowed);
            assertThat(parsed).hasSize(1);
            assertThat(parsed.get(0).verified()).isFalse();
            assertThat(parsed.get(0).sources()).isEmpty();
            assertThat(parsed.get(0).note())
                    .isEqualTo("The AI gave this answer without a source - check the records");
        }
    }
}
