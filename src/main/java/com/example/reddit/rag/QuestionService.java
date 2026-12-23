package com.example.reddit.rag;

import com.example.reddit.analysis.EvidenceSourceType;
import com.example.reddit.api.CreateQuestionRequest;
import com.example.reddit.api.QuestionCitationResponse;
import com.example.reddit.api.QuestionResponse;
import com.example.reddit.config.RagConfig;
import com.example.reddit.persistence.DatasetEntity;
import com.example.reddit.persistence.QuestionCitationEntity;
import com.example.reddit.persistence.QuestionPersistenceService;
import com.example.reddit.persistence.QuestionRunEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;

import java.util.List;

@ApplicationScoped
public class QuestionService {
    private final QuestionPersistenceService persistence;
    private final QuestionTaskExecutor executor;
    private final QuestionProcessor processor;
    private final RagConfig config;

    public QuestionService(
            QuestionPersistenceService persistence,
            QuestionTaskExecutor executor,
            QuestionProcessor processor,
            RagConfig config) {
        this.persistence = persistence;
        this.executor = executor;
        this.processor = processor;
        this.config = config;
    }

    public QuestionResponse start(long datasetId, CreateQuestionRequest request) {
        if (request == null || request.question() == null || request.question().isBlank()) {
            throw new BadRequestException("Question is required");
        }
        int topK = request.topK() == null ? config.defaultTopK() : request.topK();
        if (topK < 1 || topK > Math.max(1, config.maxTopK())) {
            throw new BadRequestException(
                    "topK must be between 1 and " + Math.max(1, config.maxTopK()));
        }
        String model = request.model() == null ? config.model() : request.model();
        QuestionRunEntity run = persistence.createRun(
                datasetId,
                request.embeddingRunId(),
                request.question(),
                model,
                config.promptVersion(),
                topK);
        try {
            executor.submit(() -> processor.process(run.id));
        } catch (RuntimeException exception) {
            persistence.fail(run.id, "Could not schedule question: " + exception.getMessage());
            throw exception;
        }
        return get(run.id);
    }

    @Transactional
    public QuestionResponse get(long questionId) {
        QuestionRunEntity run = QuestionRunEntity.findById(questionId);
        if (run == null) {
            throw new NotFoundException("Question not found: " + questionId);
        }
        return toResponse(run);
    }

    @Transactional
    public List<QuestionResponse> listForDataset(long datasetId) {
        if (DatasetEntity.findById(datasetId) == null) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
        return QuestionRunEntity.<QuestionRunEntity>find(
                        "dataset.id = ?1 order by createdAt desc", datasetId)
                .list()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    private QuestionResponse toResponse(QuestionRunEntity run) {
        List<QuestionCitationResponse> citations = QuestionCitationEntity
                .<QuestionCitationEntity>find(
                        "questionRun.id = ?1 order by rank asc", run.id)
                .list()
                .stream()
                .map(QuestionService::toCitation)
                .toList();
        return new QuestionResponse(
                run.id,
                run.dataset.id,
                run.embeddingRun.id,
                run.status,
                run.question,
                run.answer,
                run.answerable,
                run.answerModel,
                run.promptVersion,
                run.topK,
                run.retrievedCount,
                run.citationCount,
                run.createdAt,
                run.startedAt,
                run.completedAt,
                run.errorMessage,
                persistence.limitations(run.limitationsJson),
                citations);
    }

    private static QuestionCitationResponse toCitation(QuestionCitationEntity citation) {
        boolean post = citation.post != null;
        return new QuestionCitationResponse(
                citation.id,
                citation.rank,
                post ? EvidenceSourceType.POST : EvidenceSourceType.COMMENT,
                post ? citation.post.id : citation.comment.id,
                post ? citation.post.redditId : citation.comment.redditId,
                post ? citation.post.permalink : citation.comment.post.permalink,
                citation.similarity,
                citation.excerpt,
                citation.rationale);
    }
}
