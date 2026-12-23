package com.example.reddit.api;

import com.example.reddit.persistence.EmbeddingStatus;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;

@Schema(
        name = "EmbeddingRun",
        description = "Lifecycle, model provenance, and counts for one dataset indexing run.")
public record EmbeddingRunResponse(
        @Schema(example = "1") long embeddingRunId,
        @Schema(example = "51") long datasetId,
        @Schema(nullable = true, example = "101") Long analysisId,
        EmbeddingStatus status,
        @Schema(example = "nomic-embed-text:latest") String model,
        @Schema(nullable = true) String modelDigest,
        @Schema(example = "768") int dimensions,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        @Schema(nullable = true) String errorMessage,
        int inputSourceCount,
        int chunkCount) {
}
