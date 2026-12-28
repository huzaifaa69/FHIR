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
 *   <li>Allergies (sorted by criticality high-first, then newest recorded date)</li>
 *   <li>Medication-class questions (full active medication list + disclaimer; never yes/no)</li>
 *   <li>Medication-indication / treatment-for-condition questions (full active medication list + disclaimer)</li>
 *   <li>Out-of-scope topics not read by this app (smoking, tobacco, alcohol, family history, vaccination, surgery, occupation, diet, exercise, pregnancy)</li>
 *   <li>Specific medication questions ("taking X?", "on X?", "prescribed X?", "any X?")</li>
 *   <li>Named lab/vital test lookups ("latest X", "last X", "X readings", "X history", "X trend", "all X", "is X getting worse/better/normal?")</li>
 *   <li>General active medications, active conditions/diagnoses, and visit count/date lookups</li>
 * </ul>
 */
@Component
public class ClinicalQuestionRouter {

    public static final String DRUG_CLASS_DISCLAIMER =
            "The record lists these medications; the app cannot determine drug classes, please check against the list.";

    public static final String MEDICATION_INDICATION_DISCLAIMER =
            "The record does not state what each medicine is for; please check the list.";

    public static final String OUT_OF_SCOPE_RESPONSE =
            "Not in the record. This app reads visits, lab results and vitals, medicines, diagnoses, allergies and appointments.";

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

    // Questions asking what a medicine is FOR or whether the patient is treated/medicated for a condition
    private static final Pattern MEDICATION_INDICATION_QUESTION = Pattern.compile(
            "(?i)(?:"
                    + "\\b(?:medications?|medicines?|meds|drugs?|tablets?|pills?|prescriptions?|inhalers?|injections?|capsules?|syrups?|drops?|something|anything)\\s+(?:for|to\\s+treat|against)\\b|"
                    + "\\b(?:treated|treating|treatment|therapy|medicated)\\s+(?:for|of)\\b|"
                    + "\\bwhat\\s+(?:is|are)\\s+(?:this\\s+|his\\s+|her\\s+|their\\s+|the\\s+)?(?:medications?|medicines?|meds|drugs?|tablets?|pills?|inhalers?|injections?|[a-zA-Z0-9-]+)\\s+(?:prescribed\\s+|taken\\s+|used\\s+|given\\s+)?for(?:\\s*[?.!]*$)|"
                    + "\\bwhich\\s+(?:medications?|medicines?|meds|drugs?|tablets?|pills?)\\s+(?:is|are)\\s+(?:prescribed\\s+|taken\\s+|used\\s+)?for\\b"
                    + ")"
    );

    // Topics this app does not read from FHIR
    private static final Pattern OUT_OF_SCOPE_TOPIC_QUESTION = Pattern.compile(
            "(?i)\\b(?:"
                    + "smok(?:e|es|ed|ing|er|ers)|tobacco|cigarettes?|vaping|vape|gutkha|beedi|bidi|"
                    + "alcohol(?:ic|ism)?|"
                    + "family\\s+history|familial|hereditary|"
                    + "vaccin(?:e|es|ated|ation|ations)|immuniz(?:ed|ation|ations)|immunis(?:ed|ation|ations)|flu\\s+shot|booster|"
                    + "surger(?:y|ies)|surgical|procedures?|operations?|operated|"
                    + "occupation(?:al)?|profession|employment|work\\s+history|job|"
                    + "diet(?:ary)?|eating\\s+habits?|food\\s+intake|"
                    + "exercise(?:s|d|ing)?|physical\\s+activity|workouts?|"
                    + "pregnan(?:t|cy|cies)|gestation(?:al)?|obstetric|prenatal"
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

    private static final Pattern REJECTED_MED_CANDIDATE_STARTERS = Pattern.compile(
            "(?i)^(?:for|to|with|about|against|that|which|any)(?:\\s|$)"
    );
    private static final Pattern LEADING_MED_ARTICLES = Pattern.compile(
            "(?i)^(?:the|a|an)\\s+"
    );
    private static final Pattern LEADING_MED_NOUN_PREFIX = Pattern.compile(
            "(?i)^(?:medication|medicine|drug|tablet|tablets|pill|pills|inhaler|injection)\\s+(?=[a-zA-Z])"
    );
    private static final Pattern TRAILING_MED_FILLERS = Pattern.compile(
            "(?i)(?:\\s+(?:currently|right\\s+now|now|today|at\\s+present|anymore|still|in\\s+the\\s+record|on\\s+record))+$"
    );
    private static final Pattern GENERIC_NON_DRUG_TARGET = Pattern.compile(
            "(?i)^(?:"
                    + "medications?|medicines?|meds?|prescriptions?|drugs?|pills?|tablets?|capsules?|inhalers?|injections?|therapy|treatment|treatments|"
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
    private static final Pattern LAB_DIRECTION_OR_STATUS_INTENT = Pattern.compile(
            "(?i)\\b(?:worse|worsening|better|improving|improved|increasing|increased|decreasing|decreased|rising|falling|going\\s+up|going\\s+down|changing|changed|normal|abnormal|high|low|elevated|stable|controlled)\\b"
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
            "(?i)(?:"
                    + "\\b(?:visits?|visited|visiting|encounters?|last\\s+seen|been\\s+seen|come\\s+in|came\\s+in|coming\\s+in|total\\s+visits?|number\\s+of\\s+visits?|visit\\s+count)\\b|"
                    + "\\bhow\\s+(?:many\\s+times|often)\\s+(?:has|have|did|does|was|were)?\\s*(?:(?:the\\s+)?patient|he|she|they)?\\s*(?:visited?|been\\s+seen|come\\s+in|came\\s+in|seen|admitted|attended)\\b"
                    + ")"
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

        // 1. Allergies — always answered directly from the database sorted by criticality (high first), then newest date
        if (ALLERGY_QUESTION.matcher(q).find()) {
            return Optional.of(answerAllergies(allergies));
        }

        // 2. Medication-class questions — NEVER answer yes or no; always return the complete active medication list
        if (DRUG_CLASS_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedicationClass(medications));
        }

        // 3. Questions about what a medicine is FOR or whether treated for a condition — full list + indication disclaimer
        if (MEDICATION_INDICATION_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedicationIndication(medications));
        }

        // 4. Out-of-scope topics not read by this app (smoking, alcohol, family history, vaccination, surgery, etc.)
        if (OUT_OF_SCOPE_TOPIC_QUESTION.matcher(q).find()) {
            return Optional.of(answerOutOfScope());
        }

        // 5. Specific medication questions ("Is the patient taking X?", "on X?", "prescribed X?", "any X?")
        Optional<String> specificDrug = extractSpecificMedicationQuery(q, observations);
        if (specificDrug.isPresent()) {
            return Optional.of(answerSpecificMedication(specificDrug.get(), medications));
        }

        // 6. Lab and vital questions about a named test ("latest X", "last X", "X readings", "X history", "X trend", "all X", "is X getting worse?")
        if (PatientContextBuilder.mentionsClinicalTest(q, observations)) {
            if (isDirectLabOrVitalLookup(q)) {
                return Optional.of(answerNamedTestObservations(q, observations));
            }
            // Open-ended question mentioning a test (e.g., "Summarize/explain ...") goes to LLM with targeted retrieval
            return Optional.empty();
        }

        // 7. General medications list questions
        if (MEDICATION_LIST_QUESTION.matcher(q).find()) {
            return Optional.of(answerMedications(medications));
        }

        // 8. Conditions / diagnoses questions
        if (CONDITION_QUESTION.matcher(q).find()) {
            return Optional.of(answerConditions(conditions));
        }

        // 9. Visit count / last visit date questions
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

        // Strip trailing "?" and punctuation first
        String candidate = rawCandidate.replaceAll("[?.!,;:]+$", "").trim();
        candidate = candidate.replaceAll("^[\"']+|[\"']+$", "").trim();

        // Reject if candidate still contains "?" or starts with rejected prepositions/determiners
        if (candidate.isEmpty() || candidate.contains("?") || REJECTED_MED_CANDIDATE_STARTERS.matcher(candidate).find()) {
            return Optional.empty();
        }

        candidate = LEADING_MED_ARTICLES.matcher(candidate).replaceFirst("").trim();
        candidate = LEADING_MED_NOUN_PREFIX.matcher(candidate).replaceFirst("").trim();
        candidate = TRAILING_MED_FILLERS.matcher(candidate).replaceFirst("").trim();
        candidate = candidate.replaceAll("[?.!,;:]+$", "").trim();
        candidate = candidate.replaceAll("^[\"']+|[\"']+$", "").trim();

        if (candidate.length() < 2) {
            return Optional.empty();
        }
        // Re-check rejected starters and embedded "?" after article/prefix stripping
        if (candidate.contains("?") || REJECTED_MED_CANDIDATE_STARTERS.matcher(candidate).find()) {
            return Optional.empty();
        }
        // Reject indication clauses like "tablet for diabetes"
        if (candidate.toLowerCase(Locale.ROOT).contains(" for ")) {
            return Optional.empty();
        }
        // Reject dates or pure numbers (e.g., "on 2026-05-12")
        if (Character.isDigit(candidate.charAt(0))) {
            return Optional.empty();
        }
        // Reject candidates with more than 3 words
        if (candidate.split("\\s+").length > 3) {
            return Optional.empty();
        }
        // Reject generic nouns (e.g., "medicine", "medication", "drug", "tablet", "pill", "anything")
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
        String displayQuery = capitalizeFirst(drugQuery);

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
            String text = capitalizeFirst("Yes: " + String.join("; ", lines));
            SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
            return new RoutedAnswer("specific_medication", List.of(stmt), text);
        }

        if (activeMeds.isEmpty()) {
            String text = capitalizeFirst(displayQuery + " is not listed among the active medications. Active medications: None recorded");
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("specific_medication", List.of(stmt), text);
        }

        List<String> allLabels = new ArrayList<>(activeMeds.size());
        List<SourceReference> allRefs = new ArrayList<>(activeMeds.size());
        for (Medication med : activeMeds) {
            allLabels.add(formatSingleMedication(med));
            allRefs.add(new SourceReference("MedicationRequest", med.getFhirId(), formatDate(med.getAuthoredOn())));
        }
        String text = capitalizeFirst(displayQuery + " is not listed among the active medications. Active medications: "
                + String.join("; ", allLabels));
        SummaryStatement stmt = SummaryStatement.fromAi(text, allRefs, true);
        return new RoutedAnswer("specific_medication", List.of(stmt), text);
    }

    private RoutedAnswer answerMedicationIndication(List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        if (activeMeds.isEmpty()) {
            String text = capitalizeFirst("No active medications recorded. " + MEDICATION_INDICATION_DISCLAIMER);
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("medication_indication", List.of(stmt), text);
        }

        MedicationListParts parts = formatActiveMedications(activeMeds);
        String text = capitalizeFirst(parts.text() + ". " + MEDICATION_INDICATION_DISCLAIMER);
        SummaryStatement stmt = SummaryStatement.fromAi(text, parts.sources(), true);
        return new RoutedAnswer("medication_indication", List.of(stmt), text);
    }

    private RoutedAnswer answerOutOfScope() {
        String text = capitalizeFirst(OUT_OF_SCOPE_RESPONSE);
        SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
        return new RoutedAnswer("out_of_scope", List.of(stmt), text);
    }

    private boolean isDirectLabOrVitalLookup(String question) {
        if (LAB_OPEN_ENDED_SYNTHESIS.matcher(question).find()) {
            return false;
        }
        return LAB_LATEST_INTENT.matcher(question).find()
                || LAB_ALL_INTENT.matcher(question).find()
                || LAB_DIRECTION_OR_STATUS_INTENT.matcher(question).find()
                || LAB_DIRECT_QUERY.matcher(question).find();
    }

    private RoutedAnswer answerNamedTestObservations(String question, List<Observation> observations) {
        List<Observation> allSorted = (observations != null ? observations : List.<Observation>of()).stream()
                .sorted(Comparator.comparing(Observation::getEffectiveTime, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Observation::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        List<Observation> matched = PatientContextBuilder.findAllMatchingQuestionObservations(question, allSorted);
        if (matched.isEmpty()) {
            String text = capitalizeFirst(AiSummaryStatementParser.NOT_IN_RECORD);
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("lab_vital", List.of(stmt), text);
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
                || (!LAB_ALL_INTENT.matcher(question).find()
                        && !LAB_DIRECTION_OR_STATUS_INTENT.matcher(question).find()
                        && LAB_DIRECT_QUERY.matcher(question).find());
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
                line = capitalizeFirst(line);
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
                .sorted(Allergy.CRITICALITY_THEN_DATE_COMPARATOR)
                .toList();

        if (activeAllergies.isEmpty()) {
            String text = capitalizeFirst(AiSummaryStatementParser.NO_ALLERGY_INFO_RECORDED);
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("allergies", List.of(stmt), text);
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

            String line = capitalizeFirst(text.toString());
            SourceReference ref = new SourceReference(
                    "AllergyIntolerance", allergy.getFhirId(), formatDate(allergy.getRecordedDate()));
            statements.add(SummaryStatement.fromAi(line, List.of(ref), true));
            lines.add(line);
        }
        return new RoutedAnswer("allergies", List.copyOf(statements), String.join(" ", lines));
    }

    private RoutedAnswer answerMedicationClass(List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        if (activeMeds.isEmpty()) {
            String text = capitalizeFirst("No active medications recorded. " + DRUG_CLASS_DISCLAIMER);
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("medication_class", List.of(stmt), text);
        }

        MedicationListParts parts = formatActiveMedications(activeMeds);
        String text = capitalizeFirst(parts.text() + ". " + DRUG_CLASS_DISCLAIMER);
        SummaryStatement stmt = SummaryStatement.fromAi(text, parts.sources(), true);
        return new RoutedAnswer("medication_class", List.of(stmt), text);
    }

    private RoutedAnswer answerMedications(List<Medication> medications) {
        List<Medication> activeMeds = sortedActiveMedications(medications);
        if (activeMeds.isEmpty()) {
            String text = capitalizeFirst("No active medications recorded");
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("medications", List.of(stmt), text);
        }

        MedicationListParts parts = formatActiveMedications(activeMeds);
        String text = capitalizeFirst(parts.text());
        SummaryStatement stmt = SummaryStatement.fromAi(text, parts.sources(), true);
        return new RoutedAnswer("medications", List.of(stmt), text);
    }

    private RoutedAnswer answerConditions(List<Condition> conditions) {
        List<Condition> activeConditions = (conditions != null ? conditions : List.<Condition>of()).stream()
                .filter(c -> isActiveStatus(c.getClinicalStatus()))
                .sorted(Comparator.comparing(this::conditionSortDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Condition::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (activeConditions.isEmpty()) {
            String text = capitalizeFirst("No active conditions recorded");
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("conditions", List.of(stmt), text);
        }

        List<String> labels = new ArrayList<>(activeConditions.size());
        List<SourceReference> refs = new ArrayList<>(activeConditions.size());
        for (Condition cond : activeConditions) {
            String name = sanitizePlainText(nonBlankOrUnknown(cond.getDisplay(), cond.getCode()));
            String onsetYear = formatYear(cond.getOnsetDate());
            labels.add(onsetYear != null ? name + " (onset " + onsetYear + ")" : name);
            refs.add(new SourceReference("Condition", cond.getFhirId(), formatDate(conditionSortDate(cond))));
        }

        String text = capitalizeFirst("Active conditions (" + activeConditions.size() + "): " + String.join(", ", labels) + ".");
        SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
        return new RoutedAnswer("conditions", List.of(stmt), text);
    }

    private RoutedAnswer answerVisits(List<Encounter> encounters) {
        List<Encounter> sortedEncounters = (encounters != null ? encounters : List.<Encounter>of()).stream()
                .sorted(Comparator.comparing(Encounter::getStartTime, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Encounter::getFhirId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (sortedEncounters.isEmpty()) {
            String text = capitalizeFirst("No visits recorded");
            SummaryStatement stmt = SummaryStatement.fromAi(text, List.of(), true);
            return new RoutedAnswer("visits", List.of(stmt), text);
        }

        Encounter latest = sortedEncounters.get(0);
        int totalCount = sortedEncounters.size();
        String visitWord = totalCount == 1 ? "visit" : "visits";
        String latestDate = formatDate(latest.getStartTime());
        String text = capitalizeFirst(latestDate != null
                ? totalCount + " " + visitWord + " in total, most recent on " + latestDate
                : totalCount + " " + visitWord + " in total");
        List<SourceReference> refs = List.of(
                new SourceReference("Encounter", latest.getFhirId(), latestDate),
                AiSummaryStatementParser.RECORD_COUNTS_SOURCE
        );
        SummaryStatement stmt = SummaryStatement.fromAi(text, refs, true);
        return new RoutedAnswer("visits", List.of(stmt), text);
    }

    static String capitalizeFirst(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int first = text.codePointAt(0);
        if (Character.isLowerCase(first)) {
            int upper = Character.toUpperCase(first);
            return new String(Character.toChars(upper)) + text.substring(Character.charCount(first));
        }
        return text;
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
