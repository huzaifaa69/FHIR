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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministically answers structured clinical lookup questions directly from
 * the synced database before any LLM call is made, returning plain-language statements
 * with authoritative FHIR source references and {@code verified = true}.
 *
 * <p>Handled directly in code:
 * <ul>
 *   <li>Allergies</li>
 *   <li>Medication-class questions (full active medication list + disclaimer; never yes/no)</li>
 *   <li>Specific medication questions ("taking X?", "on X?", "prescribed X?", "any X?")</li>
 *   <li>Named lab/vital test lookups ("latest X", "last X", "X readings", "X history", "X trend", "all X", "what is ... X")</li>
 *   <li>General active medications, active conditions/diagnoses, and visit count/date lookups</li>
 * </ul>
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

    // Specific medication query patterns: "Is the patient taking X?", "on X?", "prescribed X?", "any X?"
    private static final Pattern SPECIFIC_MED_VERB_PATTERN = Pattern.compile(
            "(?i)\\b(?:taking|takes?|prescribed|using)\\s+(.+)"
    );
    private static final Pattern SPECIFIC_MED_ON_PATTERN = Pattern.compile(
            "(?i)^(?:(?:is|are|was|were|has|have|does|did)\\s+)?(?:(?:the\\s+)?patient|he|she|they)?\\s*(?:been\\s+)?(?:currently\\s+|still\\s+)?on\\s+(.+)"
    );
    private static final Pattern SPECIFIC_MED_ANY_PATTERN = Pattern.compile(
            "(?i)^any\\s+(.+)"
    );

    private static final Pattern LEADING_MED_FILLERS = Pattern.compile(
            "(?i)^(?:any|the|a|an)\\s+"
    );
    private static final Pattern LEADING_MED_NOUN_PREFIX = Pattern.compile(
            "(?i)^(?:medication|medicine|drug|tablet|tablets|inhaler|injection)\\s+(?=[a-zA-Z])"
    );
    private static final Pattern TRAILING_MED_FILLERS = Pattern.compile(
            "(?i)(?:\\s+(?:currently|right\\s+now|now|today|at\\s+present|anymore|still|in\\s+the\\s+record|on\\s+record|for\\s+.+))+$"
    );
    private static final Pattern GENERIC_NON_DRUG_TARGET = Pattern.compile(
            "(?i)^(?:"
                    + "medications?|medicines?|meds|prescriptions?|drugs?|pills?|tablets?|therapy|treatment|treatments|"
                    + "allerg(?:y|ies)|conditions?|diagnos(?:is|es)|problems?|illness(?:es)?|diseases?|"
                    + "visits?|encounters?|appointments?|follow[\\s-]?ups?|"
                    + "labs?|tests?|results?|readings?|values?|vitals?|observations?|records?|notes?|surveys?|"
                    + "history|diet|exercise|dialysis|oxygen|something|anything|nothing|what|which"
                    + ")$"
    );

    // Lab/vital lookup intent patterns vs open-ended LLM synthesis words
    private static final Pattern LAB_OPEN_ENDED_SYNTHESIS = Pattern.compile(
            "(?i)\\b(?:why|explain|summarize|summary|interpret|recommend|compare|cause|causes|suggest|advice|survey|prapare|assessment|plan|describe\\s+overall|care\\s+priorities|clinical\\s+progress|status)\\b"
    );
    private static final Pattern LAB_LATEST_INTENT = Pattern.compile(
            "(?i)\\b(?:latest|last|most\\s+recent|current)\\b"
    );
    private static final Pattern LAB_ALL_INTENT = Pattern.compile(
            "(?i)\\b(?:all|readings?|results?|values?|history|trend|trends|earlier|previous|recorded|over\\s+time|list|show)\\b"
    );
    private static final Pattern LAB_DIRECT_QUERY = Pattern.compile(
            "(?i)^(?:what\\s+(?:is|are|was|were)\\b|check\\b|get\\b|give\\b|does\\s+(?:the\\s+patient|he|she)\\s+have\\b)"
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

        // 3. Specific medication questions ("Is the patient taking X?", "on X?", "prescribed X?", "any X?")
        Optional<String> specificDrug = extractSpecificMedicationQuery(q, observations);
        if (specificDrug.isPresent()) {
            return Optional.of(answerSpecificMedication(specificDrug.get(), medications));
        }

        // 4. Lab and vital questions about a named test ("latest X", "last X", "X readings", "X history", "X trend", "all X", "what is ... X")
        if (PatientContextBuilder.mentionsClinicalTest(q, observations)) {
            if (isDirectLabOrVitalLookup(q)) {
                return Optional.of(answerNamedTestObservations(q, observations));
            }
            // Open-ended question mentioning a test (e.g., "Summarize/explain ...") goes to LLM with targeted retrieval
            return Optional.empty();
        }

        // 5. General medications list questions
        if (MEDICATION_LIST_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedications(medications));
        }

        // 6. Conditions / diagnoses questions
        if (CONDITION_QUESTION.matcher(q).find()) {
            return Optional.of(answerConditions(conditions));
        }

        // 7. Visit count / last visit date questions
        if (VISIT_QUESTION.matcher(q).find()) {
            return Optional.of(answerVisits(encounters));
        }

        return Optional.empty();
    }

    private Optional<String> extractSpecificMedicationQuery(String question, List<Observation> observations) {
        if (LAB_OPEN_ENDED_SYNTHESIS.matcher(question).find()) {
            return Optional.empty();
        }

        String rawCandidate = null;
        boolean explicitMedVerb = false;

        Matcher verbMatcher = SPECIFIC_MED_VERB_PATTERN.matcher(question);
        if (verbMatcher.find()) {
            rawCandidate = verbMatcher.group(1);
            explicitMedVerb = true;
        } else {
            Matcher onMatcher = SPECIFIC_MED_ON_PATTERN.matcher(question);
            if (onMatcher.find()) {
                rawCandidate = onMatcher.group(1);
                explicitMedVerb = true;
            } else {
                Matcher anyMatcher = SPECIFIC_MED_ANY_PATTERN.matcher(question);
                if (anyMatcher.find()) {
                    rawCandidate = anyMatcher.group(1);
                }
            }
        }

        if (rawCandidate == null) {
            return Optional.empty();
        }

        String candidate = rawCandidate.replaceAll("[?.!,;:]+$", "").trim();
        candidate = LEADING_MED_FILLERS.matcher(candidate).replaceFirst("").trim();
        candidate = LEADING_MED_NOUN_PREFIX.matcher(candidate).replaceFirst("").trim();
        candidate = TRAILING_MED_FILLERS.matcher(candidate).replaceFirst("").trim();
        candidate = candidate.replaceAll("^[\"']+|[\"']+$", "").trim();

        if (candidate.length() < 2) {
            return Optional.empty();
        }
        // Reject dates or pure numbers (e.g., "on 2026-05-12")
        if (Character.isDigit(candidate.charAt(0))) {
            return Optional.empty();
        }
        // Reject overly long clauses that are not drug names
        if (candidate.split("\\s+").length > 4) {
            return Optional.empty();
        }
        // Reject generic nouns (e.g., "medications", "conditions", "visits", "tests")
        if (GENERIC_NON_DRUG_TARGET.matcher(candidate).matches()) {
            return Optional.empty();
        }
        // If only matched via bare "any X" (without taking/on/prescribed), do not hijack lab/vital queries
        if (!explicitMedVerb && PatientContextBuilder.mentionsClinicalTest(candidate, observations)) {
            return Optional.empty();
        }
        // Even with "on X", ignore if the candidate is clearly a lab/vital reading phrase (e.g. "on HbA1c readings")
        if (LAB_ALL_INTENT.matcher(candidate).find() && PatientContextBuilder.mentionsClinicalTest(candidate, observations)) {
            return Optional.empty();
        }

        return Optional.of(candidate);
    }

    private RoutedAnswer answerSpecificMedication(String drugQuery, List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        String needle = drugQuery.toLowerCase(Locale.ROOT);

        List<Medication> matchingMeds = activeMeds.stream()
                .filter(m -> {
                    String display = nonBlankOrUnknown(m.getMedicationDisplay(), m.getMedicationCode());
                    return display.toLowerCase(Locale.ROOT).contains(needle);
                })
                .toList();

        if (!matchingMeds.isEmpty()) {
            List<String> lines = new ArrayList<>(matchingMeds.size());
            List<SourceReference> refs = new ArrayList<>(matchingMeds.size());
            for (Medication med : matchingMeds) {
                lines.add(formatSingleMedication(med));
                refs.add(new SourceReference("MedicationRequest", med.getFhirId(), formatDate(med.getAuthoredOn())));
            }
            String text = "Yes: " + String.join("; ", lines);
            SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
            return new RoutedAnswer("specific_medication", List.of(stmt), text);
        }

        if (activeMeds.isEmpty()) {
            String text = drugQuery + " is not listed among the active medications. Active medications: None recorded";
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("specific_medication", List.of(stmt), text);
        }

        List<String> allLabels = new ArrayList<>(activeMeds.size());
        List<SourceReference> allRefs = new ArrayList<>(activeMeds.size());
        for (Medication med : activeMeds) {
            allLabels.add(formatSingleMedication(med));
            allRefs.add(new SourceReference("MedicationRequest", med.getFhirId(), formatDate(med.getAuthoredOn())));
        }
        String text = drugQuery + " is not listed among the active medications. Active medications: "
                + String.join("; ", allLabels);
        SummaryStatement stmt = SummaryStatement.fromAi(text, allRefs, true);
        return new RoutedAnswer("specific_medication", List.of(stmt), text);
    }

    private boolean isDirectLabOrVitalLookup(String question) {
        if (LAB_OPEN_ENDED_SYNTHESIS.matcher(question).find()) {
            return false;
        }
        return LAB_LATEST_INTENT.matcher(question).find()
                || LAB_ALL_INTENT.matcher(question).find()
                || LAB_DIRECT_QUERY.matcher(question).find();
    }

    private RoutedAnswer answerNamedTestObservations(String question, List<Observation> observations) {
        List<Observation> allSorted = (observations != null ? observations : List.<Observation>of()).stream()
                .sorted(Comparator.comparing(Observation::getEffectiveTime, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Observation::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        List<Observation> matched = PatientContextBuilder.findAllMatchingQuestionObservations(question, allSorted);
        if (matched.isEmpty()) {
            SummaryStatement stmt = SummaryStatement.fromAi(
                    AiSummaryStatementParser.NOT_IN_RECORD, List.of(), true);
            return new RoutedAnswer("lab_vital", List.of(stmt), stmt.text());
        }

        // Group matched observations by test display name preserving newest-first order inside each group
        Map<String, List<Observation>> grouped = new LinkedHashMap<>();
        Map<String, String> displayByKey = new LinkedHashMap<>();
        for (Observation obs : matched) {
            String display = sanitizePlainText(nonBlankOrUnknown(obs.getCodeDisplay(), obs.getCode()));
            String key = display.toLowerCase(Locale.ROOT);
            displayByKey.putIfAbsent(key, display);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(obs);
        }

        boolean isLatestMode = LAB_LATEST_INTENT.matcher(question).find()
                || (!LAB_ALL_INTENT.matcher(question).find() && LAB_DIRECT_QUERY.matcher(question).find());
        boolean multipleTests = grouped.size() > 1;

        List<SummaryStatement> statements = new ArrayList<>(matched.size());
        List<String> summaryLines = new ArrayList<>(matched.size());

        for (Map.Entry<String, List<Observation>> entry : grouped.entrySet()) {
            String testName = displayByKey.get(entry.getKey());
            List<Observation> readings = entry.getValue();
            for (int i = 0; i < readings.size(); i++) {
                Observation obs = readings.get(i);
                String readingText = formatObservationReading(obs);
                String line;
                if (isLatestMode) {
                    if (i == 0) {
                        line = "Latest " + testName + ": " + readingText;
                    } else {
                        line = multipleTests
                                ? "Earlier " + testName + ": " + readingText
                                : "Earlier: " + readingText;
                    }
                } else {
                    line = multipleTests ? (testName + ": " + readingText) : readingText;
                }
                SourceReference ref = new SourceReference(
                        "Observation", obs.getFhirId(), formatDate(obs.getEffectiveTime()));
                statements.add(SummaryStatement.fromAi(line, List.of(ref), true));
                summaryLines.add(line);
            }
        }

        return new RoutedAnswer("lab_vital", List.copyOf(statements), String.join("; ", summaryLines));
    }

    private String formatObservationReading(Observation obs) {
        String val = sanitizePlainText(obs.getValue());
        String unit = sanitizePlainText(obs.getUnit());
        String date = formatDate(obs.getEffectiveTime());
        String valUnit = unit.isEmpty() ? val : val + " " + unit;
        return date != null ? valUnit + " on " + date : valUnit;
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

    private String formatSingleMedication(Medication med) {
        String name = sanitizePlainText(nonBlankOrUnknown(med.getMedicationDisplay(), med.getMedicationCode()));
        String dosage = sanitizePlainText(med.getDosageInstruction());
        return !dosage.isEmpty() ? name + " " + dosage : name;
    }

    private record MedicationListParts(String text, List<SourceReference> sources) {}

    private MedicationListParts formatActiveMedications(List<Medication> activeMeds) {
        List<String> labels = new ArrayList<>(activeMeds.size());
        List<SourceReference> refs = new ArrayList<>(activeMeds.size());
        for (Medication med : activeMeds) {
            labels.add(formatSingleMedication(med));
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
