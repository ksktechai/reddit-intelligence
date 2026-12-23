package com.example.reddit.embedding;

import com.example.reddit.persistence.EmbeddingPersistenceService;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.jboss.logging.Logger;

@ApplicationScoped
public class EmbeddingStartupRecovery {
    private static final Logger LOG = Logger.getLogger(EmbeddingStartupRecovery.class);

    private final EmbeddingPersistenceService persistence;

    public EmbeddingStartupRecovery(EmbeddingPersistenceService persistence) {
        this.persistence = persistence;
    }

    void onStart(@Observes StartupEvent ignored) {
        int recovered = persistence.failInterruptedRuns();
        if (recovered > 0) {
            LOG.warnf("Marked interrupted Phase 3 embedding runs failed count=%d", recovered);
        }
    }
}
