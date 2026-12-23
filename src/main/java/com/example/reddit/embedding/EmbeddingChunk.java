package com.example.reddit.embedding;

public record EmbeddingChunk(
        EmbeddingSourceType sourceType,
        long sourceId,
        long postId,
        int chunkIndex,
        String text,
        String contentHash) {
}
