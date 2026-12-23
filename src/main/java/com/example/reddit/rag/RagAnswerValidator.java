package com.example.reddit.rag;

import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@ApplicationScoped
public class RagAnswerValidator {
    private static final Logger LOG = Logger.getLogger(RagAnswerValidator.class);
    private static final List<String> REQUIRED_LIMITATIONS = List.of(
            "Reddit participants are self-selected and are not a representative sample.",
            "The cited statements are unverified user reports, opinions, or recommendations.",
            "Search-provider and comment coverage may be incomplete.");

    public RagAnswer validate(
            RagAnswerCandidate candidate,
            List<RagContextItem> context) {
        if (candidate == null) {
            throw new RagModelException("Ollama did not return a RAG answer");
        }
        Map<String, RagContextItem> sources = new LinkedHashMap<>();
        for (RagContextItem item : context) {
            sources.put(item.key(), item);
        }

        List<RagValidatedCitation> valid = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (RagCitationCandidate citation : candidate.citations()) {
            if (citation == null || citation.sourceType() == null || citation.sourceId() <= 0) {
                continue;
            }
            RagContextItem source = sources.get(citation.sourceType() + ":" + citation.sourceId());
            if (source == null || !containsExcerpt(source.sourceText(), citation.excerpt())) {
                LOG.warnf("Dropping invalid RAG citation source=%s:%d",
                        citation.sourceType(), citation.sourceId());
                continue;
            }
            String key = source.key() + ":" + normalize(citation.excerpt());
            if (!seen.add(key)) {
                continue;
            }
            valid.add(new RagValidatedCitation(
                    source.sourceType(),
                    source.sourceId(),
                    source.similarity(),
                    bounded(citation.excerpt(), 1_000),
                    bounded(citation.rationale(), 1_000)));
        }

        List<String> limitations = new ArrayList<>();
        for (String limitation : candidate.limitations()) {
            if (limitation != null && !limitation.isBlank()) {
                limitations.add(bounded(limitation.trim(), 1_000));
            }
        }
        for (String required : REQUIRED_LIMITATIONS) {
            if (limitations.stream().noneMatch(item -> item.equalsIgnoreCase(required))) {
                limitations.add(required);
            }
        }

        boolean answerable = candidate.answerable() && !valid.isEmpty();
        String answer = candidate.answer() == null ? "" : candidate.answer().trim();
        if (answerable && answer.isBlank()) {
            answerable = false;
        }
        if (!answerable) {
            answer = "The retrieved dataset sources do not provide enough validated evidence to answer this question.";
            valid = List.of();
        }
        return new RagAnswer(
                answerable,
                bounded(answer, 20_000),
                List.copyOf(valid),
                List.copyOf(limitations));
    }

    private static boolean containsExcerpt(String source, String excerpt) {
        if (source == null || excerpt == null || excerpt.isBlank()) {
            return false;
        }
        return normalize(source).contains(normalize(excerpt));
    }

    private static String normalize(String value) {
        return value.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private static String bounded(String value, int maximum) {
        if (value == null) {
            return "";
        }
        return value.substring(0, Math.min(value.length(), maximum));
    }
}
