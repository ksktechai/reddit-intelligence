package com.example.reddit.persistence;

import com.example.reddit.rag.QuestionRunContext;
import com.example.reddit.rag.RagAnswer;
import com.example.reddit.rag.RagValidatedCitation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;

import java.time.Instant;
import java.util.List;

@ApplicationScoped
public class QuestionPersistenceService {
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public QuestionPersistenceService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Transactional
    public QuestionRunEntity createRun(
            long datasetId,
            Long requestedEmbeddingRunId,
            String question,
            String answerModel,
            String promptVersion,
            int topK) {
        DatasetEntity dataset = DatasetEntity.findById(datasetId);
        if (dataset == null) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
        if (question == null || question.isBlank()) {
            throw new BadRequestException("Question is required");
        }
        EmbeddingRunEntity embeddingRun = requestedEmbeddingRunId == null
                ? EmbeddingRunEntity.<EmbeddingRunEntity>find(
                        "dataset.id = ?1 and status = ?2 order by completedAt desc, id desc",
                        datasetId,
                        EmbeddingStatus.COMPLETED).firstResult()
                : EmbeddingRunEntity.findById(requestedEmbeddingRunId);
        if (embeddingRun == null) {
            throw new ClientErrorException(
                    "Dataset has no completed embedding run: " + datasetId,
                    Response.Status.CONFLICT);
        }
        if (embeddingRun.dataset.id != datasetId) {
            throw new BadRequestException(
                    "Embedding run " + embeddingRun.id + " does not belong to dataset " + datasetId);
        }
        if (embeddingRun.status != EmbeddingStatus.COMPLETED) {
            throw new ClientErrorException(
                    "Embedding run must be COMPLETED before asking questions: " + embeddingRun.id,
                    Response.Status.CONFLICT);
        }
        long active = QuestionRunEntity.count(
                "dataset.id = ?1 and (status = ?2 or status = ?3)",
                datasetId,
                QuestionStatus.PENDING,
                QuestionStatus.RUNNING);
        if (active > 0) {
            throw new ClientErrorException(
                    "Dataset already has an active question: " + datasetId,
                    Response.Status.CONFLICT);
        }

        QuestionRunEntity run = new QuestionRunEntity();
        run.dataset = dataset;
        run.embeddingRun = embeddingRun;
        run.status = QuestionStatus.PENDING;
        run.question = question;
        run.answerModel = answerModel;
        run.promptVersion = promptVersion;
        run.topK = topK;
        run.createdAt = Instant.now();
        run.persistAndFlush();
        return run;
    }

    @Transactional
    public QuestionRunContext begin(long questionId) {
        QuestionRunEntity run = requiredRun(questionId);
        if (run.status != QuestionStatus.PENDING) {
            throw new IllegalStateException("Question is not pending: " + questionId);
        }
        run.status = QuestionStatus.RUNNING;
        run.startedAt = Instant.now();
        run.errorMessage = null;
        return new QuestionRunContext(
                run.id,
                run.dataset.id,
                run.embeddingRun.id,
                run.embeddingRun.analysisRun == null ? null : run.embeddingRun.analysisRun.id,
                run.embeddingRun.model,
                run.answerModel,
                run.promptVersion,
                run.question,
                run.topK);
    }

    @Transactional
    public void complete(long questionId, RagAnswer answer, int retrievedCount) {
        QuestionRunEntity run = requiredRun(questionId);
        if (run.status != QuestionStatus.RUNNING) {
            throw new IllegalStateException("Question is not running: " + questionId);
        }
        run.answer = answer.answer();
        run.answerable = answer.answerable();
        run.limitationsJson = json(answer.limitations());
        int rank = 0;
        for (RagValidatedCitation citation : answer.citations()) {
            QuestionCitationEntity entity = new QuestionCitationEntity();
            entity.questionRun = run;
            entity.rank = ++rank;
            entity.similarity = citation.similarity();
            entity.excerpt = citation.excerpt();
            entity.rationale = citation.rationale();
            switch (citation.sourceType()) {
                case POST -> entity.post = RedditPostEntity.findById(citation.sourceId());
                case COMMENT -> entity.comment = RedditCommentEntity.findById(citation.sourceId());
            }
            entity.persist();
        }
        run.status = QuestionStatus.COMPLETED;
        run.completedAt = Instant.now();
        run.errorMessage = null;
        run.retrievedCount = retrievedCount;
        run.citationCount = rank;
    }

    @Transactional
    public void fail(long questionId, String errorMessage) {
        QuestionRunEntity run = requiredRun(questionId);
        run.status = QuestionStatus.FAILED;
        run.completedAt = Instant.now();
        run.errorMessage = errorMessage;
    }

    @Transactional
    public int failInterruptedRuns() {
        List<QuestionRunEntity> interrupted = QuestionRunEntity
                .<QuestionRunEntity>find(
                        "status = ?1 or status = ?2",
                        QuestionStatus.PENDING,
                        QuestionStatus.RUNNING)
                .list();
        Instant now = Instant.now();
        for (QuestionRunEntity run : interrupted) {
            run.status = QuestionStatus.FAILED;
            run.completedAt = now;
            run.errorMessage = "Application restarted before the question completed";
        }
        return interrupted.size();
    }

    public List<String> limitations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored question limitations JSON is invalid", exception);
        }
    }

    private String json(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not persist question limitations", exception);
        }
    }

    private static QuestionRunEntity requiredRun(long id) {
        QuestionRunEntity run = QuestionRunEntity.findById(id);
        if (run == null) {
            throw new NotFoundException("Question not found: " + id);
        }
        return run;
    }
}
