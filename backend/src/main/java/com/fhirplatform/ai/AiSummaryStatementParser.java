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
    public static final int DEFAULT_MAX_AI_STATEMENTS = 1;
    public static final String RECORD_COUNTS_TYPE = "System";
    public static final String RECORD_COUNTS_ID = "RECORD COUNTS";
    public static final SourceReference RECORD_COUNTS_SOURCE =
            new SourceReference(RECORD_COUNTS_TYPE, RECORD_COUNTS_ID, null);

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
                    + "not (?:found|mentioned|available|provided|documented|recorded) in (?:the )?(?:available )?(?:patient )?records?|"
                    + "cannot find|"
                    + "unable to find|"
                    + "could not find|"
                    + "no record of)"
    );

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
                } else if (looksLikeCitationAttempt(bracketContent)) {
                    // Strip unverified/hallucinated citation tags so the LLM cannot invent fake source IDs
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
            if (!hasAllergySources && NO_ALLERGY_INFO_RECORDED.equalsIgnoreCase(normalizedNoPunct)) {
                statements.add(SummaryStatement.fromAi(NO_ALLERGY_INFO_RECORDED, List.of(), true));
                continue;
            }

            // 4. Lines WITHOUT validated citations: check missing-info pattern next
            if (MISSING_INFO_PATTERN.matcher(statementText).find()) {
                statements.add(SummaryStatement.fromAi(NOT_IN_RECORD, List.of(), true));
            } else {
                // Uncited factual claim -> mark as unverified
                statements.add(SummaryStatement.fromAi(statementText, List.of(), false));
            }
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

    private boolean looksLikeCitationAttempt(String bracketContent) {
        String lower = bracketContent.toLowerCase(Locale.ROOT);
        return lower.contains("patient/")
                || lower.contains("observation/")
                || lower.contains("encounter/")
                || lower.contains("medicationrequest/")
                || lower.contains("medication/")
                || lower.contains("appointment/")
                || lower.contains("condition/")
                || lower.contains("allergyintolerance/")
                || lower.contains("allergy/")
                || lower.contains("source:");
    }
}
