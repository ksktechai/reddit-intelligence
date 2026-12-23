package com.example.reddit.embedding;

import com.example.reddit.config.EmbeddingConfig;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@ApplicationScoped
public class EmbeddingTaskExecutor {
    private final ExecutorService executor;

    public EmbeddingTaskExecutor(EmbeddingConfig config) {
        executor = Executors.newFixedThreadPool(
                Math.max(1, config.maxConcurrentRuns()),
                Thread.ofVirtual().name("reddit-embedding-", 0).factory());
    }

    public void submit(Runnable task) {
        executor.submit(task);
    }

    @PreDestroy
    void close() {
        executor.close();
    }
}
