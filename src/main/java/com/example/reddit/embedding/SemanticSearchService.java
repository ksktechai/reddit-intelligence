package com.example.reddit.embedding;

import com.example.reddit.api.SemanticSearchRequest;
import com.example.reddit.api.SemanticSearchResponse;
import com.example.reddit.api.SemanticSearchResultResponse;
import com.example.reddit.config.RagConfig;
import com.example.reddit.persistence.AnalysisRunEntity;
import com.example.reddit.persistence.AnalysisStatus;
import com.example.reddit.persistence.ContentEmbeddingEntity;
import com.example.reddit.persistence.EmbeddingRunEntity;
import com.example.reddit.persistence.EmbeddingStatus;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@ApplicationScoped
public class SemanticSearchService {
    private final EntityManager entityManager;
    private final EmbeddingModel embeddingModel;
    private final RagConfig config;

    public SemanticSearchService(
            EntityManager entityManager,
            EmbeddingModel embeddingModel,
            RagConfig config) {
        this.entityManager = entityManager;
        this.embeddingModel = embeddingModel;
        this.config = config;
    }

    public SemanticSearchResponse search(long datasetId, SemanticSearchRequest request) {
        if (request == null || request.query() == null || request.query().isBlank()) {
            throw new BadRequestException("Semantic search query is required");
        }
        SearchPlan plan = resolvePlan(datasetId, request);
        float[] queryVector = embeddingModel.embed(
                plan.embeddingRun().model, List.of(request.query())).getFirst();
        List<SemanticSearchResultResponse> results = query(
                datasetId,
                plan.analysisId(),
                plan.embeddingRun().model,
                queryVector,
                plan.sourceTypes(),
                plan.topK(),
                plan.minSimilarity());
        return new SemanticSearchResponse(
                datasetId,
                plan.embeddingRun().id,
                plan.embeddingRun().model,
                request.query(),
                plan.topK(),
                plan.minSimilarity(),
                results);
    }

    @Transactional
    public SearchPlan resolvePlan(long datasetId, SemanticSearchRequest request) {
        EmbeddingRunEntity run = request.embeddingRunId() == null
                ? EmbeddingRunEntity.<EmbeddingRunEntity>find(
                        "dataset.id = ?1 and status = ?2 order by completedAt desc, id desc",
                        datasetId,
                        EmbeddingStatus.COMPLETED).firstResult()
                : EmbeddingRunEntity.findById(request.embeddingRunId());
        if (run == null) {
            throw new ClientErrorException(
                    "Dataset has no completed embedding run: " + datasetId,
                    Response.Status.CONFLICT);
        }
        if (run.dataset.id != datasetId) {
            throw new BadRequestException(
                    "Embedding run " + run.id + " does not belong to dataset " + datasetId);
        }
        if (run.status != EmbeddingStatus.COMPLETED) {
            throw new ClientErrorException(
                    "Embedding run must be COMPLETED before search: " + run.id,
                    Response.Status.CONFLICT);
        }

        Long analysisId = request.analysisId() != null
                ? request.analysisId()
                : run.analysisRun == null ? null : run.analysisRun.id;
        if (analysisId != null) {
            AnalysisRunEntity analysis = AnalysisRunEntity.findById(analysisId);
            if (analysis == null) {
                throw new NotFoundException("Analysis not found: " + analysisId);
            }
            if (analysis.dataset.id != datasetId) {
                throw new BadRequestException(
                        "Analysis " + analysisId + " does not belong to dataset " + datasetId);
            }
            if (analysis.status != AnalysisStatus.COMPLETED) {
                throw new ClientErrorException(
                        "Analysis must be COMPLETED before its claims can be searched: " + analysisId,
                        Response.Status.CONFLICT);
            }
        }

        int topK = request.topK() == null ? config.defaultTopK() : request.topK();
        if (topK < 1 || topK > Math.max(1, config.maxTopK())) {
            throw new BadRequestException(
                    "topK must be between 1 and " + Math.max(1, config.maxTopK()));
        }
        double minimum = request.minSimilarity() == null
                ? config.minSimilarity()
                : request.minSimilarity();
        Set<EmbeddingSourceType> types = request.sourceTypes().isEmpty()
                ? EnumSet.allOf(EmbeddingSourceType.class)
                : EnumSet.copyOf(request.sourceTypes());
        return new SearchPlan(run, analysisId, Set.copyOf(types), topK, minimum);
    }

    @Transactional
    public List<SemanticSearchResultResponse> query(
            long datasetId,
            Long analysisId,
            String model,
            float[] queryVector,
            Set<EmbeddingSourceType> sourceTypes,
            int topK,
            double minSimilarity) {
        List<Object[]> rows = entityManager.createQuery("""
                        select embedding, cosine_distance(embedding.embedding, :queryVector)
                        from ContentEmbeddingEntity embedding
                        left join embedding.post directPost
                        left join embedding.comment directComment
                        left join embedding.claim claim
                        left join claim.run claimRun
                        where embedding.model = :model
                          and embedding.sourceType in :sourceTypes
                          and (
                            directPost.id in (
                              select post.id from DatasetEntity dataset join dataset.posts post
                              where dataset.id = :datasetId)
                            or directComment.id in (
                              select comment.id from DatasetEntity dataset join dataset.comments comment
                              where dataset.id = :datasetId)
                            or claimRun.id = :analysisId
                          )
                          and (1.0 - cosine_distance(embedding.embedding, :queryVector)) >= :minSimilarity
                        order by cosine_distance(embedding.embedding, :queryVector), embedding.id
                        """, Object[].class)
                .setParameter("queryVector", queryVector)
                .setParameter("model", model)
                .setParameter("sourceTypes", sourceTypes)
                .setParameter("datasetId", datasetId)
                .setParameter("analysisId", analysisId == null ? -1L : analysisId)
                .setParameter("minSimilarity", minSimilarity)
                .setMaxResults(topK)
                .getResultList();

        List<SemanticSearchResultResponse> results = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            Object[] row = rows.get(index);
            results.add(toResponse(
                    index + 1,
                    (ContentEmbeddingEntity) row[0],
                    1.0 - ((Number) row[1]).doubleValue()));
        }
        return List.copyOf(results);
    }

    private static SemanticSearchResultResponse toResponse(
            int rank,
            ContentEmbeddingEntity embedding,
            double similarity) {
        return switch (embedding.sourceType) {
            case POST -> new SemanticSearchResultResponse(
                    rank,
                    embedding.sourceType,
                    embedding.post.id,
                    embedding.post.redditId,
                    null,
                    embedding.chunkIndex,
                    similarity,
                    embedding.post.title,
                    embedding.textSnapshot,
                    embedding.post.permalink,
                    embedding.post.createdAt);
            case COMMENT -> new SemanticSearchResultResponse(
                    rank,
                    embedding.sourceType,
                    embedding.comment.id,
                    embedding.comment.redditId,
                    null,
                    embedding.chunkIndex,
                    similarity,
                    embedding.comment.post.title,
                    embedding.textSnapshot,
                    embedding.comment.post.permalink,
                    embedding.comment.createdAt);
            case CLAIM -> new SemanticSearchResultResponse(
                    rank,
                    embedding.sourceType,
                    embedding.claim.id,
                    null,
                    embedding.claim.run.id,
                    embedding.chunkIndex,
                    similarity,
                    embedding.claim.topic.name,
                    embedding.textSnapshot,
                    null,
                    embedding.claim.run.completedAt);
        };
    }

    public record SearchPlan(
            EmbeddingRunEntity embeddingRun,
            Long analysisId,
            Set<EmbeddingSourceType> sourceTypes,
            int topK,
            double minSimilarity) {
    }
}
