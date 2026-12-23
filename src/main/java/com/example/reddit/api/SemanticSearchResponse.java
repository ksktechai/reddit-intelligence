package com.example.reddit.api;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.util.List;

@Schema(
        name = "SemanticSearch",
        description = "Semantic retrieval metadata and ranked source chunks for one dataset query.")
public record SemanticSearchResponse(
        long datasetId,
        long embeddingRunId,
        String embeddingModel,
        String query,
        int topK,
        double minSimilarity,
        List<SemanticSearchResultResponse> results) {
}
