package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.SummaryStatement;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses raw LLM text into individual statements linked ONLY to authoritative
 * backend-provided {@link SourceReference} records, drops non-factual preamble
 * and header-only lines, cleans dangling punctuation/conjunctions left by
 * citation removal, marks uncited factual statements as {@code verified = false}
 * (except "Not in the record"), and normalizes missing-data answers with no
 * validated citation to "Not in the record".
 */
@Component
public class AiSummaryStatementParser {

    public static final String NOT_IN_RECORD = "Not in the record";
    public static final String NO_ALLERGY_INFO_RECORDED = "No allergy information recorded";
    public static final String BARE_YES_NO_NOTE =
            "The AI gave this answer without a source - check the records";
    public static final int DEFAULT_MAX_AI_STATEMENTS = 1;
    public static final int DEFAULT_MAX_QUESTION_STATEMENTS = 12;
    public static final String RECORD_COUNTS_TYPE = "System";
    public static final String RECORD_COUNTS_ID = "RECORD COUNTS";
    public static final SourceReference RECORD_COUNTS_SOURCE =
            new SourceReference(RECORD_COUNTS_TYPE, RECORD_COUNTS_ID, null);

    private static final Set<String> PRESERVED_SURVEY_BRACKETS = Set.of("prapare", "phenx", "#", "/a");
    private static final Pattern BARE_YES_NO_PATTERN = Pattern.compile("(?i)^(?:yes|no)[.!?]*$");

    private static final Pattern BRACKET_CITATION = Pattern.compile("\\[([^\\]]+)]");
    private static final Pattern LEADING_BULLET = Pattern.compile("^\\s*(?:[-*•]|\\d+[.)])\\s+");
    private static final Pattern PREAMBLE_LINE = Pattern.compile(
            "(?i)^(?:"
                    + "here\\s+(?:is|are)\\s+(?:a\\s+|the\\s+)?(?:concise\\s+|brief\\s+)?(?:summary|overview|clinical\\s+summary).*|"
                    + "below\\s+(?:is|are)\\s+(?:a\\s+|the\\s+)?(?:concise\\s+|brief\\s+)?(?:summary|overview).*|"
                    + "(?:concise\\s+|brief\\s+|clinical\\s+)?summary\\s+of\\s+(?:the\\s+)?(?:patient'?s?\\s+)?(?:clinical\\s+)?records.*|"
                    + "based\\s+on\\s+(?:the\\s+)?(?:provided\\s+)?(?:patient\\s+)?records?,?\\s*(?:here\\s+(?:is|are).*)?"
                    + ")$"
    );
    private static final Pattern MARKDOWN_HEADING_ONLY = Pattern.compile(
            "^(?:#{1,6}\\s+.+|\\*\\*[^*]+\\*\\*:?)$"
    );
    private static final Pattern HAS_ALPHANUMERIC = Pattern.compile("[\\p{L}\\p{N}]");
    private static final Pattern TRAILING_DANGLING_CONJUNCTION = Pattern.compile(
            "(?i)(?:^|[,;\\s]+)\\b(?:and|or|to)\\s*([.!?])?$"
    );
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+(?:\\.\\d+)?");

    private static final Pattern OVERVIEW_DISALLOWED_WORDING = Pattern.compile(
            "(?i)\\b(?:"
                    + "first|"
                    + "previous|"
                    + "since|"
                    + "past|"
                    + "recent|"
                    + "currently|"
                    + "years?|"
                    + "months?|"
                    + "improved|"
                    + "worsened|"
                    + "increased|"
                    + "decreased|"
                    + "normal|"
                    + "abnormal|"
                    + "high|"
                    + "low|"
                    + "elevated|"
                    + "better|"
                    + "worse"
                    + ")\\b"
    );

    private static final Pattern DISALLOWED_AI_WORDING = Pattern.compile(
            "(?i)\\b(?:"
                    + "first\\s+time|"
                    + "previous\\s+visit|"
                    + "since|"
                    + "improved|"
                    + "worsened|"
                    + "increased|"
                    + "decreased|"
                    + "normal|"
                    + "abnormal|"
                    + "high|"
                    + "low|"
                    + "elevated|"
                    + "better|"
                    + "worse"
                    + ")\\b"
    );

    private static final Pattern MISSING_INFO_PATTERN = Pattern.compile(
            "(?i)(not in the record|"
                    + "do not contain enough information|"
                    + "does not contain enough information|"
                    + "does not contain (?:any )?information|"
                    + "no information (?:is )?(?:available|found|provided|recorded)|"
                    + "no information (?:about|on|regarding|for)\\b|"
                    + "no mention of\\b|"
                    + "\\bnot mentioned\\b|"
                    + "\\bnot found\\b|"
                    + "\\bnot listed\\b|"
                    + "\\bnot available\\b|"
                    + "no data (?:on|about|for|available|found|recorded)\\b|"
                    + "not (?:found|mentioned|available|provided|documented|recorded) in (?:the )?(?:available )?(?:patient )?records?|"
                    + "cannot find|"
                    + "unable to find|"
                    + "could not find|"
                    + "no record of)"
    );

    /**
     * Parses the single-sentence AI overview (at most 1 statement), attaches authoritative citations
     * deterministically in code (always {@code Patient/<id>} plus each active {@code Condition/<id>}
     * whose name appears in the sentence), and runs the overview safety net marking the statement
     * {@code verified = false} if it contains any number other than the patient's age (outside matched
     * condition names), the patient's first name or surname, or any disallowed time/comparison word.
     */
    public List<SummaryStatement> parseOverview(String rawResponse, PatientContext.OverviewMetadata metadata) {
        if (rawResponse == null || rawResponse.isBlank()) {
            return List.of(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
        }

        String[] lines = rawResponse.split("\\R+");
        for (String rawLine : lines) {
            String trimmedRaw = rawLine.trim();
            if (trimmedRaw.isBlank() || MARKDOWN_HEADING_ONLY.matcher(trimmedRaw).matches()) {
                continue;
            }
            String line = LEADING_BULLET.matcher(trimmedRaw).replaceFirst("").trim();
            if (line.isBlank()) {
                continue;
            }

            // Strip any bracketed citation tags the model might still emit; overview citations are attached by code
            Matcher matcher = BRACKET_CITATION.matcher(line);
            StringBuilder stripped = new StringBuilder();
            boolean strippedAnyBracket = false;
            while (matcher.find()) {
                String content = matcher.group(1);
                if (!isPreservedSurveyBracket(content)) {
                    matcher.appendReplacement(stripped, "");
                    strippedAnyBracket = true;
                } else {
                    matcher.appendReplacement(stripped, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(stripped);

            String statementText = cleanStatementText(stripped.toString(), strippedAnyBracket);
            if (statementText.isBlank() || !HAS_ALPHANUMERIC.matcher(statementText).find()) {
                continue;
            }
            if (isPreambleOrHeaderOnly(statementText)) {
                continue;
            }
            if (NOT_IN_RECORD.equalsIgnoreCase(statementText.replaceAll("[.!?]+$", "").trim())) {
                return List.of(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
            }

            List<SourceReference> codeSources = new ArrayList<>();
            List<String> matchedConditionNames = new ArrayList<>();
            if (metadata != null) {
                if (metadata.patientSource() != null) {
                    codeSources.add(metadata.patientSource());
                }
                String lowerText = statementText.toLowerCase(Locale.ROOT);
                for (PatientContext.ActiveConditionInfo cond : metadata.activeConditions()) {
                    if (cond == null || cond.name() == null || cond.name().isBlank()) {
                        continue;
                    }
                    String condName = cond.name().trim();
                    if (lowerText.contains(condName.toLowerCase(Locale.ROOT))) {
                        matchedConditionNames.add(condName);
                        if (cond.sourceReference() != null && !codeSources.contains(cond.sourceReference())) {
                            codeSources.add(cond.sourceReference());
                        }
                    }
                }
            }

            boolean verified = isSafeOverviewStatement(statementText, metadata, matchedConditionNames);
            return List.of(SummaryStatement.fromAi(statementText, codeSources, verified));
        }

        return List.of(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
    }

    private boolean isSafeOverviewStatement(
            String statementText,
            PatientContext.OverviewMetadata metadata,
            List<String> matchedConditionNames) {
        if (statementText == null || statementText.isBlank()) {
            return false;
        }

        // 1. Must NOT include the patient's first name or surname
        if (metadata != null) {
            if (containsNamePart(statementText, metadata.firstName())
                    || containsNamePart(statementText, metadata.lastName())) {
                return false;
            }
        }

        // 2. Must NOT contain any number other than the patient's age
        //    (numbers embedded inside verbatim active condition names such as "Type 2 diabetes mellitus"
        //     or "Chronic kidney disease stage 3" are excluded before scanning for stray numbers)
        String textForNumberCheck = statementText;
        if (matchedConditionNames != null && !matchedConditionNames.isEmpty()) {
            List<String> sortedByLength = new ArrayList<>(matchedConditionNames);
            sortedByLength.sort((a, b) -> Integer.compare(b.length(), a.length()));
            for (String condName : sortedByLength) {
                textForNumberCheck = textForNumberCheck.replaceAll(
                        "(?i)" + Pattern.quote(condName), " ");
            }
        }
        String expectedAgeStr = (metadata != null && metadata.ageYears() != null)
                ? String.valueOf(metadata.ageYears())
                : null;
        Matcher numMatcher = NUMBER_PATTERN.matcher(textForNumberCheck);
        while (numMatcher.find()) {
            String foundNum = numMatcher.group();
            if (expectedAgeStr == null || !expectedAgeStr.equals(foundNum)) {
                return false;
            }
        }

        // 3. Must NOT contain any disallowed time or comparison word.
        //    Mask only the exact "<age>-year-old" / "<age> years old" age phrase so "62-year-old" does not
        //    false-positive on "year", while "in the past year" / "last year" still triggers verified=false.
        String textForWordCheck = statementText;
        if (expectedAgeStr != null) {
            textForWordCheck = textForWordCheck.replaceAll(
                    "(?i)\\b" + Pattern.quote(expectedAgeStr) + "[\\s-]+years?[\\s-]+old\\b",
                    "AGE_EXPRESSION");
        }
        if (OVERVIEW_DISALLOWED_WORDING.matcher(textForWordCheck).find()) {
            return false;
        }

        return true;
    }

    private boolean containsNamePart(String text, String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String trimmed = name.trim();
        if (Pattern.compile("(?i)\\b" + Pattern.quote(trimmed) + "\\b").matcher(text).find()) {
            return true;
        }
        for (String token : trimmed.split("\\s+")) {
            if (token.length() >= 2
                    && Pattern.compile("(?i)\\b" + Pattern.quote(token) + "\\b").matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    public List<SummaryStatement> parse(String rawResponse, List<SourceReference> authoritativeSources) {
        return parse(rawResponse, authoritativeSources, 0);
    }

    public List<SummaryStatement> parse(String rawResponse, List<SourceReference> authoritativeSources, int maxStatements) {
        if (rawResponse == null || rawResponse.isBlank()) {
            return List.of(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
        }

        Map<String, SourceReference> lookup = buildAuthoritativeLookup(authoritativeSources);
        boolean hasAllergySources = authoritativeSources != null && authoritativeSources.stream()
                .anyMatch(s -> s != null && "AllergyIntolerance".equalsIgnoreCase(s.resourceType()));
        List<SummaryStatement> statements = new ArrayList<>();

        String[] lines = rawResponse.split("\\R+");
        for (String rawLine : lines) {
            if (maxStatements > 0 && statements.size() >= maxStatements) {
                break;
            }
            String trimmedRaw = rawLine.trim();
            if (trimmedRaw.isBlank()) {
                continue;
            }
            if (MARKDOWN_HEADING_ONLY.matcher(trimmedRaw).matches()) {
                continue;
            }

            String line = LEADING_BULLET.matcher(trimmedRaw).replaceFirst("").trim();
            if (line.isBlank()) {
                continue;
            }

            // 1. Extract and validate bracketed citations FIRST
            List<SourceReference> matchedSources = new ArrayList<>();
            Set<String> seenKeys = new HashSet<>();
            boolean strippedCitation = false;

            Matcher matcher = BRACKET_CITATION.matcher(line);
            StringBuilder cleaned = new StringBuilder();
            while (matcher.find()) {
                String bracketContent = matcher.group(1);
                List<SourceReference> extracted = extractAuthoritativeSources(bracketContent, lookup);
                if (!extracted.isEmpty()) {
                    for (SourceReference ref : extracted) {
                        String key = ref.resourceType() + "/" + ref.resourceId();
                        if (seenKeys.add(key)) {
                            matchedSources.add(ref);
                        }
                    }
                    // Strip validated citation brackets from display text (sources are rendered cleanly as tags)
                    matcher.appendReplacement(cleaned, "");
                    strippedCitation = true;
                } else if (!isPreservedSurveyBracket(bracketContent)) {
                    // Strip unverified/hallucinated citation tags and unknown section tags like [Allergies] or [Records]
                    matcher.appendReplacement(cleaned, "");
                    strippedCitation = true;
                } else {
                    matcher.appendReplacement(cleaned, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(cleaned);

            String statementText = cleanStatementText(cleaned.toString(), strippedCitation);

            // Drop statements left empty or punctuation-only after cleaning
            if (statementText.isBlank() || !HAS_ALPHANUMERIC.matcher(statementText).find()) {
                continue;
            }

            // Drop uncited preamble and header-only lines (e.g., "Here is a concise summary...", "...show:")
            if (matchedSources.isEmpty() && isPreambleOrHeaderOnly(statementText)) {
                continue;
            }

            // 2. Lines WITH validated citations are kept as-is (MISSING_INFO_PATTERN is NOT applied),
            //    but the safety net marks the AI statement unverified if it contains forbidden wording.
            if (!matchedSources.isEmpty()) {
                boolean safe = !containsDisallowedAiWording(statementText);
                statements.add(SummaryStatement.fromAi(statementText, matchedSources, safe));
                continue;
            }

            // 3. Lines WITHOUT validated citations: allow mandated no-allergy fallback only when no allergy records exist
            String normalizedNoPunct = statementText.replaceAll("[.!?]+$", "").trim();
            if (NO_ALLERGY_INFO_RECORDED.equalsIgnoreCase(normalizedNoPunct)) {
                if (!hasAllergySources) {
                    statements.add(SummaryStatement.fromAi(NO_ALLERGY_INFO_RECORDED, List.of(), true));
                } else {
                    statements.add(SummaryStatement.fromAi(statementText, List.of(), false));
                }
                continue;
            }

            // 4. Lines WITHOUT validated citations: check missing-info pattern next
            if (MISSING_INFO_PATTERN.matcher(statementText).find()) {
                statements.add(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
            } else if (BARE_YES_NO_PATTERN.matcher(statementText).matches()) {
                // Bare "Yes" or "No" with no source tag -> unverified with explicit clinician note
                statements.add(SummaryStatement.fromAi(statementText, List.of(), false, BARE_YES_NO_NOTE));
            } else {
                // Uncited factual claim -> mark as unverified
                statements.add(SummaryStatement.fromAi(statementText, List.of(), false));
            }
        }

        // If the LLM answer contains at least one real statement, remove any "Not in the record" bullet beside it
        boolean hasRealStatement = statements.stream()
                .anyMatch(s -> !NOT_IN_RECORD.equalsIgnoreCase(s.text()));
        if (hasRealStatement) {
            statements.removeIf(s -> NOT_IN_RECORD.equalsIgnoreCase(s.text()));
        }

        if (statements.isEmpty()) {
            return List.of(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
        }
        return List.copyOf(statements);
    }

    private String cleanStatementText(String text, boolean stripTrailingColon) {
        String result = text.replaceAll("\\s*\\|\\s*", ", ").trim();
        String previous;
        do {
            previous = result;
            result = result
                    .replaceAll("\\s{2,}", " ")
                    // Remove empty parentheses left behind by stripped citations, e.g. "()" or "( , )"
                    .replaceAll("\\(\\s*[,;:\\s]*\\)", "")
                    // Remove spaces immediately inside parentheses/brackets: "( text )" -> "(text)"
                    .replaceAll("([(\\[])\\s+", "$1")
                    .replaceAll("\\s+([)\\]])", "$1")
                    // Remove dangling punctuation or conjunctions right before a closing parenthesis
                    .replaceAll("(?i)[,;\\s]+\\b(?:and|or)\\s*\\)", ")")
                    .replaceAll("[,;:]+\\s*([)\\]])", "$1")
                    // Remove space before punctuation (".", ",", ";", ":", "!", "?")
                    .replaceAll("\\s+([.,;:!?])", "$1")
                    // Collapse repeated commas/semicolons/colons/periods left behind by stripped citations
                    .replaceAll(",(?:\\s*,)+", ",")
                    .replaceAll(";(?:\\s*;)+", ";")
                    .replaceAll(":(?:\\s*:)+", ":")
                    .replaceAll("\\.{2,}", ".")
                    // Remove commas/semicolons/colons directly before terminal punctuation (e.g. ",." or ":." -> ".")
                    .replaceAll("[,;:]+\\s*([.!?])", "$1")
                    // Remove trailing commas/semicolons (and trailing colon left after citation stripping)
                    .replaceAll(stripTrailingColon ? "[,;:]+\\s*$" : "[,;]+\\s*$", "")
                    .trim();

            // Strip trailing dangling conjunctions ("and", "and.", "or.", "to.") left by stripped citations
            Matcher conjMatcher = TRAILING_DANGLING_CONJUNCTION.matcher(result);
            if (conjMatcher.find()) {
                String terminal = conjMatcher.group(1);
                result = result.substring(0, conjMatcher.start()).trim() + (terminal != null ? terminal : "");
            }
        } while (!result.equals(previous));

        return result;
    }

    private boolean containsDisallowedAiWording(String text) {
        return text != null && DISALLOWED_AI_WORDING.matcher(text).find();
    }

    private boolean isPreambleOrHeaderOnly(String text) {
        if (text.endsWith(":")) {
            return true;
        }
        return PREAMBLE_LINE.matcher(text).matches();
    }

    private Map<String, SourceReference> buildAuthoritativeLookup(List<SourceReference> sources) {
        Map<String, SourceReference> map = new HashMap<>();
        if (sources == null) {
            return map;
        }
        for (SourceReference ref : sources) {
            if (ref == null || ref.resourceId() == null) {
                continue;
            }
            String fullKey = (ref.resourceType() + "/" + ref.resourceId()).toLowerCase(Locale.ROOT);
            map.put(fullKey, ref);
            map.putIfAbsent(ref.resourceId().toLowerCase(Locale.ROOT), ref);
        }
        return map;
    }

    private List<SourceReference> extractAuthoritativeSources(String bracketContent, Map<String, SourceReference> lookup) {
        List<SourceReference> found = new ArrayList<>();
        String[] parts = bracketContent.split("[,;]");
        for (String part : parts) {
            // Handle formats like "Observation/mock-obs-1 | 2024-05-01", "Observation: mock-obs-1", or "RECORD COUNTS"
            String head = part.split("\\|")[0].trim();
            String lowerHead = head.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
            if ("record counts".equals(lowerHead) || "system/record counts".equals(lowerHead)) {
                found.add(RECORD_COUNTS_SOURCE);
                continue;
            }
            String normalized = head.replaceAll("\\s*:\\s*", "/").toLowerCase(Locale.ROOT);
            SourceReference ref = lookup.get(normalized);
            if (ref == null) {
                int slash = normalized.indexOf('/');
                if (slash >= 0 && slash + 1 < normalized.length()) {
                    ref = lookup.get(normalized.substring(slash + 1).trim());
                }
            }
            if (ref != null) {
                found.add(ref);
            }
        }
        return found;
    }

    private boolean isPreservedSurveyBracket(String bracketContent) {
        if (bracketContent == null) {
            return false;
        }
        return PRESERVED_SURVEY_BRACKETS.contains(bracketContent.trim().toLowerCase(Locale.ROOT));
    }
}
