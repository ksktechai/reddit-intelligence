package com.example.reddit.embedding;

import com.example.reddit.config.EmbeddingConfig;
import com.example.reddit.persistence.EmbeddingPersistenceService;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@ApplicationScoped
public class EmbeddingProcessor {
    private static final Logger LOG = Logger.getLogger(EmbeddingProcessor.class);

    private final EmbeddingPersistenceService persistence;
    private final EmbeddingChunker chunker;
    private final EmbeddingModel model;
    private final EmbeddingConfig config;

    public EmbeddingProcessor(
            EmbeddingPersistenceService persistence,
            EmbeddingChunker chunker,
            EmbeddingModel model,
            EmbeddingConfig config) {
        this.persistence = persistence;
        this.chunker = chunker;
        this.model = model;
        this.config = config;
    }

    public void process(long runId) {
        try {
            EmbeddingRunContext run = persistence.begin(runId);
            EmbeddingDatasetSource source = persistence.loadDatasetSource(
                    run.datasetId(), run.analysisId());
            List<EmbeddingChunk> chunks = chunker.chunk(source.documents());
            if (chunks.isEmpty()) {
                throw new EmbeddingModelException("Dataset has no usable text to embed");
            }
            LOG.infof(
                    "Starting Phase 3 embedding runId=%d datasetId=%d model=%s sources=%d chunks=%d",
                    run.runId(), run.datasetId(), run.model(), source.documents().size(), chunks.size());

            EmbeddedChunk[] embedded = new EmbeddedChunk[chunks.size()];
            List<Integer> missingIndexes = new ArrayList<>();
            int reused = 0;
            for (int index = 0; index < chunks.size(); index++) {
                EmbeddingChunk chunk = chunks.get(index);
                float[] existing = persistence.findReusableVector(
                        chunk.sourceType(),
                        chunk.sourceId(),
                        chunk.chunkIndex(),
                        run.model(),
                        chunk.contentHash());
                if (existing == null) {
                    missingIndexes.add(index);
                } else {
                    embedded[index] = new EmbeddedChunk(chunk, existing);
                    reused++;
                }
            }

            int batchSize = Math.max(1, config.batchSize());
            for (int offset = 0; offset < missingIndexes.size(); offset += batchSize) {
                List<Integer> indexes = missingIndexes.subList(
                        offset, Math.min(missingIndexes.size(), offset + batchSize));
                List<String> inputs = indexes.stream()
                        .map(index -> chunks.get(index).text())
                        .toList();
                List<float[]> vectors = model.embed(run.model(), inputs);
                for (int index = 0; index < indexes.size(); index++) {
                    int target = indexes.get(index);
                    embedded[target] = new EmbeddedChunk(chunks.get(target), vectors.get(index));
                }
            }

            List<EmbeddedChunk> completed = Arrays.stream(embedded).toList();
            persistence.complete(run.runId(), completed, source.documents().size());
            LOG.infof(
                    "Completed Phase 3 embedding runId=%d chunks=%d reused=%d generated=%d",
                    run.runId(), chunks.size(), reused, missingIndexes.size());
        } catch (RuntimeException exception) {
            LOG.errorf(exception, "Phase 3 embedding failed runId=%d", runId);
            try {
                persistence.fail(runId, safeMessage(exception));
            } catch (RuntimeException persistenceFailure) {
                LOG.errorf(persistenceFailure, "Could not mark embedding run failed runId=%d", runId);
            }
        }
    }

    private static String safeMessage(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message.substring(0, Math.min(message.length(), 4_000));
    }
}
