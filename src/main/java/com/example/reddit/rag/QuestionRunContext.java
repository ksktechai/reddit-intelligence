package com.example.reddit.rag;

public record QuestionRunContext(
        long questionId,
        long datasetId,
        long embeddingRunId,
        Long analysisId,
        String embeddingModel,
        String answerModel,
        String promptVersion,
        String question,
        int topK) {
}
