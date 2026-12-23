package com.example.reddit.config;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "embedding")
public interface EmbeddingConfig {
    String model();

    int dimensions();

    String apiKey();

    int maxRetries();

    long retryDelay();

    int batchSize();

    int maxInputChars();

    int chunkOverlapChars();

    int maxConcurrentRuns();

    boolean logPayloads();
}
