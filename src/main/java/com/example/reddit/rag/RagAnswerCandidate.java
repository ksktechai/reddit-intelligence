package com.example.reddit.rag;

import java.util.List;

public record RagAnswerCandidate(
        boolean answerable,
        String answer,
        List<RagCitationCandidate> citations,
        List<String> limitations) {

    public RagAnswerCandidate {
        citations = citations == null ? List.of() : List.copyOf(citations);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
    }
}
