package com.example.reddit.embedding;

import com.example.reddit.api.CreateEmbeddingRunRequest;
import com.example.reddit.api.EmbeddingRunResponse;
import com.example.reddit.config.EmbeddingConfig;
import com.example.reddit.persistence.DatasetEntity;
import com.example.reddit.persistence.EmbeddingPersistenceService;
import com.example.reddit.persistence.EmbeddingRunEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.NotFoundException;

import java.util.List;

@ApplicationScoped
public class EmbeddingService {
    private final EmbeddingPersistenceService persistence;
    private final EmbeddingTaskExecutor executor;
    private final EmbeddingProcessor processor;
    private final EmbeddingConfig config;

    public EmbeddingService(
            EmbeddingPersistenceService persistence,
            EmbeddingTaskExecutor executor,
            EmbeddingProcessor processor,
            EmbeddingConfig config) {
        this.persistence = persistence;
        this.executor = executor;
        this.processor = processor;
        this.config = config;
    }

    public EmbeddingRunResponse start(long datasetId, CreateEmbeddingRunRequest request) {
        String model = request == null || request.model() == null
                ? config.model()
                : request.model();
        Long analysisId = request == null ? null : request.analysisId();
        EmbeddingRunEntity run = persistence.createRun(
                datasetId, analysisId, model, config.dimensions());
        try {
            executor.submit(() -> processor.process(run.id));
        } catch (RuntimeException exception) {
            persistence.fail(run.id, "Could not schedule embedding run: " + exception.getMessage());
            throw exception;
        }
        return get(run.id);
    }

    @Transactional
    public EmbeddingRunResponse get(long runId) {
        EmbeddingRunEntity run = EmbeddingRunEntity.findById(runId);
        if (run == null) {
            throw new NotFoundException("Embedding run not found: " + runId);
        }
        return toResponse(run);
    }

    @Transactional
    public List<EmbeddingRunResponse> listForDataset(long datasetId) {
        if (DatasetEntity.findById(datasetId) == null) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
        return EmbeddingRunEntity.<EmbeddingRunEntity>find(
                        "dataset.id = ?1 order by createdAt desc", datasetId)
                .list()
                .stream()
                .map(EmbeddingService::toResponse)
                .toList();
    }

    private static EmbeddingRunResponse toResponse(EmbeddingRunEntity run) {
        return new EmbeddingRunResponse(
                run.id,
                run.dataset.id,
                run.analysisRun == null ? null : run.analysisRun.id,
                run.status,
                run.model,
                run.modelDigest,
                run.dimensions,
                run.createdAt,
                run.startedAt,
                run.completedAt,
                run.errorMessage,
                run.inputSourceCount,
                run.chunkCount);
    }
}
