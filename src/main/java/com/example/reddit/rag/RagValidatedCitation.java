package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;

public record RagValidatedCitation(
        EvidenceSourceType sourceType,
        long sourceId,
        double similarity,
        String excerpt,
        String rationale) {
}
