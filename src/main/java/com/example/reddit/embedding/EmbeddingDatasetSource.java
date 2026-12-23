package com.example.reddit.embedding;

import java.util.List;

public record EmbeddingDatasetSource(
        long datasetId,
        Long analysisId,
        List<EmbeddingSourceDocument> documents) {
}
