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
}
