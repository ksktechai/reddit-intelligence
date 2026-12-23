package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;

public record RagCitationCandidate(
        EvidenceSourceType sourceType,
        long sourceId,
        String excerpt,
        String rationale) {
}
