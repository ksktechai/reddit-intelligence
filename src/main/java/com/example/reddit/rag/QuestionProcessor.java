package com.example.reddit.rag;

import com.example.reddit.api.SemanticSearchRequest;
import com.example.reddit.api.SemanticSearchResponse;
import com.example.reddit.config.RagConfig;
import com.example.reddit.embedding.SemanticSearchService;
import com.example.reddit.persistence.QuestionPersistenceService;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.util.List;
import java.util.Set;

@ApplicationScoped
public class QuestionProcessor {
    private static final Logger LOG = Logger.getLogger(QuestionProcessor.class);

    private final QuestionPersistenceService persistence;
    private final SemanticSearchService searchService;
    private final RagContextBuilder contextBuilder;
    private final RagAnswerModel answerModel;
    private final RagAnswerValidator validator;
    private final RagConfig config;

    public QuestionProcessor(
            QuestionPersistenceService persistence,
            SemanticSearchService searchService,
            RagContextBuilder contextBuilder,
            RagAnswerModel answerModel,
            RagAnswerValidator validator,
            RagConfig config) {
        this.persistence = persistence;
        this.searchService = searchService;
        this.contextBuilder = contextBuilder;
        this.answerModel = answerModel;
        this.validator = validator;
        this.config = config;
    }

    public void process(long questionId) {
        try {
            QuestionRunContext run = persistence.begin(questionId);
            LOG.infof(
                    "Starting Phase 3 question questionId=%d datasetId=%d embeddingRunId=%d model=%s",
                    run.questionId(), run.datasetId(), run.embeddingRunId(), run.answerModel());
            SemanticSearchResponse search = searchService.search(
                    run.datasetId(),
                    new SemanticSearchRequest(
                            run.question(),
                            run.topK(),
                            config.minSimilarity(),
                            Set.of(),
                            run.embeddingRunId(),
                            run.analysisId()));
            List<RagContextItem> context = contextBuilder.build(search.results());
            RagAnswerCandidate candidate = context.isEmpty()
                    ? new RagAnswerCandidate(
                            false,
                            "The dataset did not return relevant sources.",
                            List.of(),
                            List.of("No source passed the configured semantic-similarity threshold."))
                    : answerModel.answer(run.answerModel(), run.question(), context);
            RagAnswer validated = validator.validate(candidate, context);
            persistence.complete(questionId, validated, context.size());
            LOG.infof(
                    "Completed Phase 3 question questionId=%d answerable=%s retrieved=%d citations=%d",
                    questionId, validated.answerable(), context.size(), validated.citations().size());
        } catch (RuntimeException exception) {
            LOG.errorf(exception, "Phase 3 question failed questionId=%d", questionId);
            try {
                persistence.fail(questionId, safeMessage(exception));
            } catch (RuntimeException persistenceFailure) {
                LOG.errorf(persistenceFailure, "Could not mark question failed questionId=%d", questionId);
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
