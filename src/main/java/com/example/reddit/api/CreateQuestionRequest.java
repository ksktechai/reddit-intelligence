package com.example.reddit.api;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(
        name = "CreateQuestionRequest",
        description = "A grounded dataset question and optional retrieval/model overrides.")
public record CreateQuestionRequest(
        @Schema(
                description = "Research question answered only from retrieved dataset sources.",
                example = "What barriers do international graduates report in the New Zealand job market?")
        @Size(min = 2, max = 2_000)
        String question,

        @Schema(description = "Retrieval limit. Omit to use RAG_DEFAULT_TOP_K.", example = "12")
        @Positive
        Integer topK,

        @Schema(description = "Completed embedding run. Omit to use the latest completed run.", example = "1")
        @Positive
        Long embeddingRunId,

        @Schema(description = "Answer model. Omit to use RAG_MODEL.", example = "gpt-oss:20b")
        @Size(max = 200)
        @Pattern(regexp = "^[A-Za-z0-9._:/-]+$", message = "must be a valid Ollama model name")
        String model) {

    public CreateQuestionRequest {
        question = question == null ? null : question.trim();
        model = model == null || model.isBlank() ? null : model.trim();
    }
}
