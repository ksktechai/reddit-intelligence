package com.example.reddit.config;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "rag")
public interface RagConfig {
    String model();

    String promptVersion();

    int defaultTopK();

    int maxTopK();

    double minSimilarity();

    int maxContextChars();

    int maxConcurrentQuestions();
}
