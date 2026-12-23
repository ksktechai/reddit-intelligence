package com.example.reddit.embedding;

public record EmbeddingRunContext(
        long runId,
        long datasetId,
        Long analysisId,
        String model,
        int dimensions) {
}
