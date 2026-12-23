package com.example.reddit.rag;

import com.example.reddit.config.RagConfig;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@ApplicationScoped
public class QuestionTaskExecutor {
    private final ExecutorService executor;

    public QuestionTaskExecutor(RagConfig config) {
        executor = Executors.newFixedThreadPool(
                Math.max(1, config.maxConcurrentQuestions()),
                Thread.ofVirtual().name("reddit-question-", 0).factory());
    }

    public void submit(Runnable task) {
        executor.submit(task);
    }

    @PreDestroy
    void close() {
        executor.close();
    }
}
