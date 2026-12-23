package com.fhirplatform.ai;

import com.fhirplatform.ai.PatientContext.SourceReference;
import com.fhirplatform.ai.dto.SummaryStatement;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses raw LLM text into individual statements linked ONLY to authoritative
 * backend-provided {@link SourceReference} records, marks uncited statements as
 * {@code verified = false} (except "Not in the record"), and normalizes missing-data
 * answers with no validated citation to "Not in the record".
 */
@Component
public class AiSummaryStatementParser {

    public static final String NOT_IN_RECORD = "Not in the record";

    private static final Pattern BRACKET_CITATION = Pattern.compile("\\[([^\\]]+)]");
    private static final Pattern LEADING_BULLET = Pattern.compile("^\\s*(?:[-*•]|\\d+[.)])\\s+");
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
        if (rawResponse == null || rawResponse.isBlank()) {
            return List.of(new SummaryStatement(NOT_IN_RECORD, List.of(), true));
        }

        Map<String, SourceReference> lookup = buildAuthoritativeLookup(authoritativeSources);
        List<SummaryStatement> statements = new ArrayList<>();

        String[] lines = rawResponse.split("\\R+");
        for (String rawLine : lines) {
            String line = LEADING_BULLET.matcher(rawLine.trim()).replaceFirst("").trim();
            if (line.isBlank()) {
                continue;
            }

            // 1. Extract and validate bracketed citations FIRST
            List<SourceReference> matchedSources = new ArrayList<>();
            Set<String> seenKeys = new HashSet<>();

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
                } else if (looksLikeCitationAttempt(bracketContent)) {
                    // Strip unverified/hallucinated citation tags so the LLM cannot invent fake source IDs
                    matcher.appendReplacement(cleaned, "");
                } else {
                    matcher.appendReplacement(cleaned, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(cleaned);

            String statementText = cleaned.toString()
                    .replaceAll("\\s{2,}", " ")
                    .replaceAll("\\s+([.,;:])", "$1")
                    .trim();

            if (statementText.isBlank()) {
                continue;
            }

            // 2. Lines WITH validated citations are kept as-is (MISSING_INFO_PATTERN is NOT applied)
            if (!matchedSources.isEmpty()) {
                statements.add(new SummaryStatement(statementText, List.copyOf(matchedSources), true));
                continue;
            }

            // 3. Lines WITHOUT validated citations: check missing-info pattern first
            if (MISSING_INFO_PATTERN.matcher(statementText).find()) {
                statements.add(new SummaryStatement(NOT_IN_RECORD, List.of(), true));
            } else {
                // Uncited factual claim -> mark as unverified
                statements.add(new SummaryStatement(statementText, List.of(), false));
            }
        }

        if (statements.isEmpty()) {
            return List.of(new SummaryStatement(NOT_IN_RECORD, List.of(), true));
        }
        return List.copyOf(statements);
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
            // Handle formats like "Observation/mock-obs-1 | 2024-05-01" or "Observation: mock-obs-1"
            String head = part.split("\\|")[0].trim();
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
                || lower.contains("source:");
    }
}
