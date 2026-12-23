package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagAnswerValidatorTest {
    private final RagAnswerValidator validator = new RagAnswerValidator();
    private final RagContextItem source = new RagContextItem(
            EvidenceSourceType.POST,
            11,
            "abc",
            "/r/example/comments/abc",
            0.91,
            "Direct semantic match.",
            "Title: Graduate salary\nBody: The starting salary was 65k per year.");

    @Test
    void retainsOnlyVerbatimKnownCitations() {
        RagAnswer answer = validator.validate(
                new RagAnswerCandidate(
                        true,
                        "A participant reported a 65k starting salary.",
                        List.of(
                                new RagCitationCandidate(
                                        EvidenceSourceType.POST,
                                        11,
                                        "The starting salary was 65k per year.",
                                        "Direct report."),
                                new RagCitationCandidate(
                                        EvidenceSourceType.POST,
                                        999,
                                        "Invented evidence",
                                        "Invalid.")),
                        List.of()),
                List.of(source));

        assertTrue(answer.answerable());
        assertEquals(1, answer.citations().size());
        assertEquals(0.91, answer.citations().getFirst().similarity());
        assertTrue(answer.limitations().size() >= 3);
    }

    @Test
    void replacesUnsupportedAnswerWithInsufficientEvidence() {
        RagAnswer answer = validator.validate(
                new RagAnswerCandidate(
                        true,
                        "Unsupported answer.",
                        List.of(new RagCitationCandidate(
                                EvidenceSourceType.POST,
                                11,
                                "A sentence not present in the source.",
                                "Invalid.")),
                        List.of()),
                List.of(source));

        assertFalse(answer.answerable());
        assertTrue(answer.citations().isEmpty());
        assertTrue(answer.answer().contains("do not provide enough"));
    }
}
