package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;

public record RagContextItem(
        EvidenceSourceType sourceType,
        long sourceId,
        String redditId,
        String permalink,
        double similarity,
        String retrievalNote,
        String sourceText) {

    public String key() {
        return sourceType + ":" + sourceId;
    }
}
