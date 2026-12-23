package com.example.reddit.rag;

import java.util.List;

public record RagAnswer(
        boolean answerable,
        String answer,
        List<RagValidatedCitation> citations,
        List<String> limitations) {
}
