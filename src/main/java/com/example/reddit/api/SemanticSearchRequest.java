package com.example.reddit.api;

import com.example.reddit.embedding.EmbeddingSourceType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.util.Set;

@Schema(
        name = "SemanticSearchRequest",
        description = "Dataset-scoped semantic retrieval options.")
public record SemanticSearchRequest(
        @Schema(
                description = "Natural-language query embedded with the model used by the selected indexing run.",
                example = "What difficulties do international graduates report when looking for work?")
        @Size(min = 2, max = 2_000)
        String query,

        @Schema(
                description = "Maximum number of matching chunks. Omit to use RAG_DEFAULT_TOP_K.",
                example = "12")
        @Positive
        Integer topK,

        @Schema(
                description = "Minimum cosine similarity. Omit to use RAG_MIN_SIMILARITY.",
                example = "0.2")
        @DecimalMin("-1.0")
        @DecimalMax("1.0")
        Double minSimilarity,

        @Schema(
                description = "Source categories to search. Empty or omitted searches posts, comments, and claims.")
        Set<EmbeddingSourceType> sourceTypes,

        @Schema(
                description = "Completed embedding run to use. Omit to use the latest completed run.",
                example = "1")
        @Positive
        Long embeddingRunId,

        @Schema(
                description = "Completed analysis whose claims may be searched. Omit to use the analysis selected by the embedding run.",
                example = "101")
        @Positive
        Long analysisId) {

    public SemanticSearchRequest {
        query = query == null ? null : query.trim();
        sourceTypes = sourceTypes == null ? Set.of() : Set.copyOf(sourceTypes);
    }
}
