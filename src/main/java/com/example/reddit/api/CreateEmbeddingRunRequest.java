package com.example.reddit.api;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(
        name = "CreateEmbeddingRunRequest",
        description = "Optional analysis and embedding-model selection for indexing a dataset.")
public record CreateEmbeddingRunRequest(
        @Schema(
                description = "Completed analysis whose validated claims should be indexed. "
                        + "Omit to use the latest completed analysis, when available.",
                example = "101")
        @Positive
        Long analysisId,

        @Schema(
                description = "Ollama embedding model. Omit to use EMBEDDING_MODEL.",
                example = "nomic-embed-text:latest")
        @Size(max = 200)
        @Pattern(regexp = "^[A-Za-z0-9._:/-]+$", message = "must be a valid Ollama model name")
        String model) {

    public CreateEmbeddingRunRequest {
        model = model == null || model.isBlank() ? null : model.trim();
    }
}
