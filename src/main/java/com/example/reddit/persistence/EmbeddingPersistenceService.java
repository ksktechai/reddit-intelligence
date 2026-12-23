package com.example.reddit.persistence;

import com.example.reddit.embedding.EmbeddedChunk;
import com.example.reddit.embedding.EmbeddingDatasetSource;
import com.example.reddit.embedding.EmbeddingRunContext;
import com.example.reddit.embedding.EmbeddingSourceDocument;
import com.example.reddit.embedding.EmbeddingSourceType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@ApplicationScoped
public class EmbeddingPersistenceService {

    @Transactional
    public EmbeddingRunEntity createRun(
            long datasetId,
            Long requestedAnalysisId,
            String model,
            int dimensions) {
        DatasetEntity dataset = DatasetEntity.findById(datasetId);
        if (dataset == null) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
        if (dataset.status != DatasetStatus.COMPLETED) {
            throw new ClientErrorException(
                    "Dataset must be COMPLETED before indexing: " + datasetId,
                    Response.Status.CONFLICT);
        }
        if (dataset.posts.isEmpty()) {
            throw new BadRequestException("Dataset has no posts to index: " + datasetId);
        }
        if (dimensions != 768) {
            throw new BadRequestException(
                    "Embedding dimensions must be 768 for the current vector schema");
        }
        long activeRuns = EmbeddingRunEntity.count(
                "dataset.id = ?1 and (status = ?2 or status = ?3)",
                datasetId,
                EmbeddingStatus.PENDING,
                EmbeddingStatus.RUNNING);
        if (activeRuns > 0) {
            throw new ClientErrorException(
                    "Dataset already has an active embedding run: " + datasetId,
                    Response.Status.CONFLICT);
        }

        AnalysisRunEntity analysis = requestedAnalysisId == null
                ? latestCompletedAnalysis(datasetId)
                : requiredCompletedAnalysis(datasetId, requestedAnalysisId);

        EmbeddingRunEntity run = new EmbeddingRunEntity();
        run.dataset = dataset;
        run.analysisRun = analysis;
        run.status = EmbeddingStatus.PENDING;
        run.model = model;
        run.dimensions = dimensions;
        run.createdAt = Instant.now();
        run.persistAndFlush();
        return run;
    }

    @Transactional
    public EmbeddingRunContext begin(long runId) {
        EmbeddingRunEntity run = requiredRun(runId);
        if (run.status != EmbeddingStatus.PENDING) {
            throw new IllegalStateException("Embedding run is not pending: " + runId);
        }
        run.status = EmbeddingStatus.RUNNING;
        run.startedAt = Instant.now();
        run.errorMessage = null;
        return new EmbeddingRunContext(
                run.id,
                run.dataset.id,
                run.analysisRun == null ? null : run.analysisRun.id,
                run.model,
                run.dimensions);
    }

    @Transactional
    public EmbeddingDatasetSource loadDatasetSource(long datasetId, Long analysisId) {
        DatasetEntity dataset = DatasetEntity.findById(datasetId);
        if (dataset == null) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
        List<RedditPostEntity> posts = dataset.posts.stream()
                .sorted(Comparator.comparing(
                        (RedditPostEntity post) -> post.createdAt,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(post -> post.id))
                .toList();
        List<EmbeddingSourceDocument> documents = new ArrayList<>();
        for (RedditPostEntity post : posts) {
            documents.add(new EmbeddingSourceDocument(
                    EmbeddingSourceType.POST,
                    post.id,
                    post.id,
                    postDocument(post)));
            List<RedditCommentEntity> comments = dataset.comments.stream()
                    .filter(comment -> comment.post.id.equals(post.id))
                    .sorted(Comparator.comparing(
                            (RedditCommentEntity comment) -> comment.createdAt,
                            Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparingInt(comment -> comment.depth)
                            .thenComparing(comment -> comment.id))
                    .toList();
            for (RedditCommentEntity comment : comments) {
                if (comment.deleted || comment.body == null || comment.body.isBlank()) {
                    continue;
                }
                documents.add(new EmbeddingSourceDocument(
                        EmbeddingSourceType.COMMENT,
                        comment.id,
                        post.id,
                        commentDocument(post, comment)));
            }
        }

        if (analysisId != null) {
            requiredCompletedAnalysis(datasetId, analysisId);
            List<AnalysisClaimEntity> claims = AnalysisClaimEntity
                    .<AnalysisClaimEntity>find(
                            "run.id = ?1 order by confidence desc, id asc", analysisId)
                    .list();
            for (AnalysisClaimEntity claim : claims) {
                documents.add(new EmbeddingSourceDocument(
                        EmbeddingSourceType.CLAIM,
                        claim.id,
                        0,
                        claimDocument(claim)));
            }
        }
        return new EmbeddingDatasetSource(datasetId, analysisId, List.copyOf(documents));
    }

    @Transactional
    public float[] findReusableVector(
            EmbeddingSourceType sourceType,
            long sourceId,
            int chunkIndex,
            String model,
            String contentHash) {
        String sourceField = switch (sourceType) {
            case POST -> "post.id";
            case COMMENT -> "comment.id";
            case CLAIM -> "claim.id";
        };
        ContentEmbeddingEntity existing = ContentEmbeddingEntity
                .<ContentEmbeddingEntity>find(
                        sourceField + " = ?1 and chunkIndex = ?2 and model = ?3 and contentHash = ?4",
                        sourceId,
                        chunkIndex,
                        model,
                        contentHash)
                .firstResult();
        return existing == null ? null : existing.embedding.clone();
    }

    @Transactional
    public void complete(
            long runId,
            List<EmbeddedChunk> chunks,
            int inputSourceCount) {
        EmbeddingRunEntity run = requiredRun(runId);
        if (run.status != EmbeddingStatus.RUNNING) {
            throw new IllegalStateException("Embedding run is not running: " + runId);
        }

        Set<SourceKey> sources = new LinkedHashSet<>();
        for (EmbeddedChunk embedded : chunks) {
            sources.add(new SourceKey(
                    embedded.chunk().sourceType(), embedded.chunk().sourceId()));
        }
        for (SourceKey source : sources) {
            deleteExisting(source, run.model);
        }

        Map<Long, RedditPostEntity> posts = new HashMap<>();
        Map<Long, RedditCommentEntity> comments = new HashMap<>();
        Map<Long, AnalysisClaimEntity> claims = new HashMap<>();
        Instant now = Instant.now();
        for (EmbeddedChunk embedded : chunks) {
            ContentEmbeddingEntity entity = new ContentEmbeddingEntity();
            entity.sourceType = embedded.chunk().sourceType();
            entity.chunkIndex = embedded.chunk().chunkIndex();
            entity.textSnapshot = embedded.chunk().text();
            entity.contentHash = embedded.chunk().contentHash();
            entity.model = run.model;
            entity.modelDigest = run.modelDigest;
            entity.dimensions = run.dimensions;
            entity.embedding = embedded.vector();
            entity.createdAt = now;
            switch (embedded.chunk().sourceType()) {
                case POST -> entity.post = posts.computeIfAbsent(
                        embedded.chunk().sourceId(), id -> RedditPostEntity.findById(id));
                case COMMENT -> entity.comment = comments.computeIfAbsent(
                        embedded.chunk().sourceId(), id -> RedditCommentEntity.findById(id));
                case CLAIM -> entity.claim = claims.computeIfAbsent(
                        embedded.chunk().sourceId(), id -> AnalysisClaimEntity.findById(id));
            }
            entity.persist();
        }

        run.status = EmbeddingStatus.COMPLETED;
        run.completedAt = now;
        run.errorMessage = null;
        run.inputSourceCount = inputSourceCount;
        run.chunkCount = chunks.size();
    }

    @Transactional
    public void fail(long runId, String errorMessage) {
        EmbeddingRunEntity run = requiredRun(runId);
        run.status = EmbeddingStatus.FAILED;
        run.completedAt = Instant.now();
        run.errorMessage = errorMessage;
    }

    @Transactional
    public int failInterruptedRuns() {
        List<EmbeddingRunEntity> interrupted = EmbeddingRunEntity
                .<EmbeddingRunEntity>find(
                        "status = ?1 or status = ?2",
                        EmbeddingStatus.PENDING,
                        EmbeddingStatus.RUNNING)
                .list();
        Instant now = Instant.now();
        for (EmbeddingRunEntity run : interrupted) {
            run.status = EmbeddingStatus.FAILED;
            run.completedAt = now;
            run.errorMessage = "Application restarted before indexing completed";
        }
        return interrupted.size();
    }

    private static void deleteExisting(SourceKey source, String model) {
        switch (source.type()) {
            case POST -> ContentEmbeddingEntity.delete(
                    "post.id = ?1 and model = ?2", source.id(), model);
            case COMMENT -> ContentEmbeddingEntity.delete(
                    "comment.id = ?1 and model = ?2", source.id(), model);
            case CLAIM -> ContentEmbeddingEntity.delete(
                    "claim.id = ?1 and model = ?2", source.id(), model);
        }
    }

    private static AnalysisRunEntity latestCompletedAnalysis(long datasetId) {
        return AnalysisRunEntity.<AnalysisRunEntity>find(
                        "dataset.id = ?1 and status = ?2 order by completedAt desc, id desc",
                        datasetId,
                        AnalysisStatus.COMPLETED)
                .firstResult();
    }

    private static AnalysisRunEntity requiredCompletedAnalysis(long datasetId, long analysisId) {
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
                    "Analysis must be COMPLETED before its claims can be indexed: " + analysisId,
                    Response.Status.CONFLICT);
        }
        return analysis;
    }

    private static String postDocument(RedditPostEntity post) {
        return "Source: Reddit post\nSubreddit: r/" + post.subreddit
                + "\nTitle: " + post.title
                + "\nBody: " + safe(post.body);
    }

    private static String commentDocument(RedditPostEntity post, RedditCommentEntity comment) {
        return "Source: Reddit comment\nSubreddit: r/" + post.subreddit
                + "\nParent post: " + post.title
                + "\nComment: " + safe(comment.body);
    }

    private static String claimDocument(AnalysisClaimEntity claim) {
        List<AnalysisEvidenceEntity> evidence = AnalysisEvidenceEntity
                .<AnalysisEvidenceEntity>find("claim.id = ?1 order by id asc", claim.id)
                .list();
        String excerpts = evidence.stream()
                .map(item -> item.excerpt)
                .filter(value -> value != null && !value.isBlank())
                .limit(4)
                .reduce((left, right) -> left + "\n- " + right)
                .orElse("No retained excerpts");
        return "Source: validated analysis claim\nTopic: " + claim.topic.name
                + "\nClaim: " + claim.claimText
                + "\nType: " + claim.claimType
                + "\nSentiment: " + claim.sentiment
                + "\nConfidence: " + claim.confidence
                + "\nEvidence excerpts:\n- " + excerpts;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static EmbeddingRunEntity requiredRun(long id) {
        EmbeddingRunEntity run = EmbeddingRunEntity.findById(id);
        if (run == null) {
            throw new NotFoundException("Embedding run not found: " + id);
        }
        return run;
    }

    private record SourceKey(EmbeddingSourceType type, long id) {
    }
}
