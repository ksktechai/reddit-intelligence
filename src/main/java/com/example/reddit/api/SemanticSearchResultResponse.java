package com.example.reddit.api;

import com.example.reddit.embedding.EmbeddingSourceType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;

@Schema(
        name = "SemanticSearchResult",
        description = "One dataset-scoped source chunk ranked by cosine similarity.")
public record SemanticSearchResultResponse(
        int rank,
        EmbeddingSourceType sourceType,
        long sourceId,
        @Schema(nullable = true) String redditId,
        @Schema(nullable = true) Long analysisId,
        int chunkIndex,
        double similarity,
        @Schema(nullable = true) String title,
        String text,
        @Schema(nullable = true) String permalink,
        @Schema(nullable = true) Instant createdAt) {
}
