package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.SummaryStatement;
import com.fhirplatform.allergy.Allergy;
import com.fhirplatform.condition.Condition;
import com.fhirplatform.encounter.Encounter;
import com.fhirplatform.medication.Medication;
import com.fhirplatform.observation.Observation;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Deterministically answers straightforward clinical lookup questions directly from
 * the synced database before any LLM call is made, returning plain-language statements
 * with authoritative FHIR source references and {@code verified = true}.
 *
 * <p>For medication-class questions (blood thinners, antibiotics, steroids, painkillers, etc.),
 * this router NEVER answers yes or no; it returns the full active medication list together with
 * a clear disclaimer stating that the app cannot determine drug classes.
 */
@Component
public class ClinicalQuestionRouter {

    public static final String DRUG_CLASS_DISCLAIMER =
            "The record lists these medications; the app cannot determine drug classes, please check against the list.";

    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);

    private static final Pattern ALLERGY_QUESTION = Pattern.compile(
            "(?i)\\b(?:allerg(?:y|ies|ic)|hypersensitivit(?:y|ies)|anaphylaxis|adverse\\s+(?:drug\\s+)?reactions?)\\b"
    );

    private static final Pattern DRUG_CLASS_QUESTION = Pattern.compile(
            "(?i)\\b(?:"
                    + "blood\\s+thinners?|"
                    + "anticoagulants?|"
                    + "antiplatelets?|"
                    + "antibiotics?|"
                    + "antimicrobials?|"
                    + "steroids?|"
                    + "corticosteroids?|"
                    + "pain\\s*killers?|"
                    + "pain\\s+relievers?|"
                    + "analgesics?|"
                    + "nsaids?|"
                    + "statins?|"
                    + "beta[\\s-]?blockers?|"
                    + "ace\\s+inhibitors?|"
                    + "diuretics?|"
                    + "antidepressants?|"
                    + "antihistamines?|"
                    + "antihypertensives?|"
                    + "opioids?|"
                    + "sedatives?|"
                    + "bronchodilators?|"
                    + "antacids?|"
                    + "proton\\s+pump\\s+inhibitors?|"
                    + "immunosuppressants?|"
                    + "drug\\s+class(?:es)?|"
                    + "medication\\s+class(?:es)?"
                    + ")\\b"
    );

    private static final Pattern MEDICATION_LIST_QUESTION = Pattern.compile(
            "(?i)\\b(?:medications?|medicines?|meds|prescriptions?)\\b"
    );

    private static final Pattern CONDITION_QUESTION = Pattern.compile(
            "(?i)\\b(?:conditions?|diagnos(?:is|es)|medical\\s+problems?|problem\\s+list|comorbidit(?:y|ies)|chronic\\s+diseases?|illness(?:es)?)\\b"
    );

    private static final Pattern VISIT_QUESTION = Pattern.compile(
            "(?i)\\b(?:visits?|encounters?|last\\s+seen)\\b"
    );

    public record RoutedAnswer(
            String category,
            List<SummaryStatement> statements,
            String summaryText
    ) {}

    public Optional<RoutedAnswer> tryRoute(
            String userQuestion,
            List<Allergy> allergies,
            List<Condition> conditions,
            List<Medication> medications,
            List<Encounter> encounters,
            List<Observation> observations) {

        if (userQuestion == null || userQuestion.isBlank()) {
            return Optional.empty();
        }
        String q = userQuestion.trim();

        // 1. Allergies — always answered directly from the database so allergies are never guessed or omitted
        if (ALLERGY_QUESTION.matcher(q).find()) {
            return Optional.of(answerAllergies(allergies));
        }

        // 2. Medication-class questions — NEVER answer yes or no; always return the complete active medication list
        if (DRUG_CLASS_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedicationClass(medications));
        }

        // If the question mentions a specific lab or vital test (e.g., "What was the HbA1c at the last visit?"),
        // do not hijack it with visit/condition/medication routing — let targeted observation retrieval + LLM answer.
        if (PatientContextBuilder.mentionsClinicalTest(q, observations)) {
            return Optional.empty();
        }

        // 3. General medications list questions
        if (MEDICATION_LIST_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedications(medications));
        }

        // 4. Conditions / diagnoses questions
        if (CONDITION_QUESTION.matcher(q).find()) {
            return Optional.of(answerConditions(conditions));
        }

        // 5. Visit count / last visit date questions
        if (VISIT_QUESTION.matcher(q).find()) {
            return Optional.of(answerVisits(encounters));
        }

        return Optional.empty();
    }

    private RoutedAnswer answerAllergies(List<Allergy> allergies) {
        List<Allergy> activeAllergies = (allergies != null ? allergies : List.<Allergy>of()).stream()
                .filter(a -> isActiveStatus(a.getClinicalStatus()))
                .sorted(Comparator.comparing(Allergy::getRecordedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Allergy::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (activeAllergies.isEmpty()) {
            SummaryStatement stmt = SummaryStatement.fromAi(
                    AiSummaryStatementParser.NO_ALLERGY_INFO_RECORDED, List.of(), true);
            return new RoutedAnswer("allergies", List.of(stmt), stmt.text());
        }

        List<SummaryStatement> statements = new ArrayList<>(activeAllergies.size());
        List<String> lines = new ArrayList<>(activeAllergies.size());
        for (Allergy allergy : activeAllergies) {
            String substance = sanitizePlainText(nonBlankOrUnknown(allergy.getSubstanceDisplay(), allergy.getSubstanceCode()));
            String criticality = sanitizePlainText(allergy.getCriticality());
            String reaction = sanitizePlainText(allergy.getReactionText());

            StringBuilder text = new StringBuilder("Allergy to ").append(substance);
            if (!criticality.isEmpty()) {
                text.append(" (").append(criticality).append(" criticality)");
            }
            if (!reaction.isEmpty()) {
                text.append(" — ").append(reaction);
            }
            text.append(".");

            SourceReference ref = new SourceReference(
                    "AllergyIntolerance", allergy.getFhirId(), formatDate(allergy.getRecordedDate()));
            statements.add(SummaryStatement.fromAi(text.toString(), List.of(ref), true));
            lines.add(text.toString());
        }
        return new RoutedAnswer("allergies", List.copyOf(statements), String.join(" ", lines));
    }

    private RoutedAnswer answerMedicationClass(List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        if (activeMeds.isEmpty()) {
            String text = "No active medications recorded. " + DRUG_CLASS_DISCLAIMER;
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("medication_class", List.of(stmt), text);
        }

        MedicationListParts parts = formatActiveMedications(activeMeds);
        String text = parts.text() + ". " + DRUG_CLASS_DISCLAIMER;
        SummaryStatement stmt = SummaryStatement.fromAi(text, parts.sources(), true);
        return new RoutedAnswer("medication_class", List.of(stmt), text);
    }

    private RoutedAnswer answerMedications(List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        if (activeMeds.isEmpty()) {
            SummaryStatement stmt = SummaryStatement.fromAi("No active medications recorded", List.of(), true);
            return new RoutedAnswer("medications", List.of(stmt), stmt.text());
        }

        MedicationListParts parts = formatActiveMedications(activeMeds);
        SummaryStatement stmt = SummaryStatement.fromAi(parts.text(), parts.sources(), true);
        return new RoutedAnswer("medications", List.of(stmt), parts.text());
    }

    private RoutedAnswer answerConditions(List<Condition> conditions) {
        List<Condition> activeConditions = (conditions != null ? conditions : List.<Condition>of()).stream()
                .filter(c -> isActiveStatus(c.getClinicalStatus()))
                .sorted(Comparator.comparing(this::conditionSortDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Condition::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (activeConditions.isEmpty()) {
            SummaryStatement stmt = SummaryStatement.fromAi("No active conditions recorded", List.of(), true);
            return new RoutedAnswer("conditions", List.of(stmt), stmt.text());
        }

        List<String> labels = new ArrayList<>(activeConditions.size());
        List<SourceReference> refs = new ArrayList<>(activeConditions.size());
        for (Condition cond : activeConditions) {
            String name = sanitizePlainText(nonBlankOrUnknown(cond.getDisplay(), cond.getCode()));
            String onsetYear = formatYear(cond.getOnsetDate());
            labels.add(onsetYear != null ? name + " (onset " + onsetYear + ")" : name);
            refs.add(new SourceReference("Condition", cond.getFhirId(), formatDate(conditionSortDate(cond))));
        }

        String text = "Active conditions (" + activeConditions.size() + "): " + String.join(", ", labels) + ".";
        SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
        return new RoutedAnswer("conditions", List.of(stmt), text);
    }

    private RoutedAnswer answerVisits(List<Encounter> encounters) {
        List<Encounter> sortedEncounters = (encounters != null ? encounters : List.<Encounter>of()).stream()
                .sorted(Comparator.comparing(Encounter::getStartTime, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Encounter::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (sortedEncounters.isEmpty()) {
            SummaryStatement stmt = SummaryStatement.fromAi("No visits recorded", List.of(), true);
            return new RoutedAnswer("visits", List.of(stmt), stmt.text());
        }

        Encounter latest = sortedEncounters.get(0);
        String latestDate = formatDate(latest.getStartTime());
        String text = latestDate != null
                ? "Visits: " + sortedEncounters.size() + " in total, most recent on " + latestDate
                : "Visits: " + sortedEncounters.size() + " in total";
        List<SourceReference> refs = List.of(
                new SourceReference("Encounter", latest.getFhirId(), latestDate),
                AiSummaryStatementParser.RECORD_COUNTS_SOURCE
        );
        SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
        return new RoutedAnswer("visits", List.of(stmt), text);
    }

    private List<Medication> sortedActiveMedications(List<Medication> medications) {
        return (medications != null ? medications : List.<Medication>of()).stream()
                .filter(m -> isActiveStatus(m.getStatus()))
                .sorted(Comparator.comparing(Medication::getAuthoredOn, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Medication::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private record MedicationListParts(String text, List<SourceReference> sources) {}

    private MedicationListParts formatActiveMedications(List<Medication> activeMeds) {
        List<String> labels = new ArrayList<>(activeMeds.size());
        List<SourceReference> refs = new ArrayList<>(activeMeds.size());
        for (Medication med : activeMeds) {
            String name = sanitizePlainText(nonBlankOrUnknown(med.getMedicationDisplay(), med.getMedicationCode()));
            String dosage = sanitizePlainText(med.getDosageInstruction());
            labels.add(!dosage.isEmpty() ? name + " " + dosage : name);
            refs.add(new SourceReference("MedicationRequest", med.getFhirId(), formatDate(med.getAuthoredOn())));
        }
        String text = "Active medications (" + activeMeds.size() + "): " + String.join("; ", labels);
        return new MedicationListParts(text, refs);
    }

    private boolean isActiveStatus(String status) {
        return status == null || status.isBlank() || "active".equalsIgnoreCase(status.trim());
    }

    private Instant conditionSortDate(Condition condition) {
        return condition.getRecordedDate() != null ? condition.getRecordedDate() : condition.getOnsetDate();
    }

    private String sanitizePlainText(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return text.replaceAll("\\s*\\|\\s*", ", ")
                .replaceAll("\\s{2,}", " ")
                .trim();
    }

    private String nonBlankOrUnknown(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return "Unknown";
    }

    private String formatDate(Instant instant) {
        return instant != null ? ISO_DATE.format(instant) : null;
    }

    private String formatYear(Instant instant) {
        return instant != null ? String.valueOf(instant.atZone(ZoneOffset.UTC).getYear()) : null;
    }
}
