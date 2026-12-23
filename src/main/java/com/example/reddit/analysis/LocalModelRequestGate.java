package com.example.reddit.analysis;

import com.example.reddit.config.LocalModelConfig;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.concurrent.Semaphore;

@ApplicationScoped
public class LocalModelRequestGate {
    private final Semaphore semaphore;

    public LocalModelRequestGate(LocalModelConfig config) {
        semaphore = new Semaphore(Math.max(1, config.maxConcurrentRequests()), true);
    }

    public Permit acquire() {
        try {
            semaphore.acquire();
            return new Permit(semaphore);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the local model", exception);
        }
    }

    public static final class Permit implements AutoCloseable {
        private final Semaphore semaphore;
        private boolean closed;

        private Permit(Semaphore semaphore) {
            this.semaphore = semaphore;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                semaphore.release();
            }
        }
    }
}
