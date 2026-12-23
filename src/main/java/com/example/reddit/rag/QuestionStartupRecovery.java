package com.example.reddit.rag;

import com.example.reddit.persistence.QuestionPersistenceService;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.jboss.logging.Logger;

@ApplicationScoped
public class QuestionStartupRecovery {
    private static final Logger LOG = Logger.getLogger(QuestionStartupRecovery.class);

    private final QuestionPersistenceService persistence;

    public QuestionStartupRecovery(QuestionPersistenceService persistence) {
        this.persistence = persistence;
    }

    void onStart(@Observes StartupEvent ignored) {
        int recovered = persistence.failInterruptedRuns();
        if (recovered > 0) {
            LOG.warnf("Marked interrupted Phase 3 questions failed count=%d", recovered);
        }
    }
}
