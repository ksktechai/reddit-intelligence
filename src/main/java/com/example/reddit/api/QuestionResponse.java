package com.example.reddit.api;

import com.example.reddit.persistence.QuestionStatus;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(
        name = "Question",
        description = "Lifecycle and citation-grounded result for one asynchronous dataset question.")
public record QuestionResponse(
        long questionId,
        long datasetId,
        long embeddingRunId,
        QuestionStatus status,
        String question,
        @Schema(nullable = true) String answer,
        @Schema(nullable = true) Boolean answerable,
        String answerModel,
        String promptVersion,
        int topK,
        int retrievedCount,
        int citationCount,
        Instant createdAt,
        @Schema(nullable = true) Instant startedAt,
        @Schema(nullable = true) Instant completedAt,
        @Schema(nullable = true) String errorMessage,
        List<String> limitations,
        List<QuestionCitationResponse> citations) {
}
