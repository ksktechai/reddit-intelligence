package com.example.reddit.embedding;

public record EmbeddingSourceDocument(
        EmbeddingSourceType sourceType,
        long sourceId,
        long postId,
        String text) {
}
