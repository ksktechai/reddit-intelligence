package com.example.reddit.embedding;

import com.example.reddit.analysis.EvidenceSourceType;
import com.example.reddit.rag.QuestionProcessor;
import com.example.reddit.rag.QuestionTaskExecutor;
import com.example.reddit.rag.RagAnswerCandidate;
import com.example.reddit.rag.RagAnswerModel;
import com.example.reddit.rag.RagCitationCandidate;
import com.example.reddit.reddit.RedditClient;
import com.example.reddit.reddit.RedditCommentThread;
import com.example.reddit.reddit.RedditPostData;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

@QuarkusTest
class Phase3RetrievalIntegrationTest {

    @InjectMock
    RedditClient redditClient;

    @InjectMock
    EmbeddingModel embeddingModel;

    @InjectMock
    EmbeddingTaskExecutor embeddingTaskExecutor;

    @InjectMock
    RagAnswerModel ragAnswerModel;

    @InjectMock
    QuestionTaskExecutor questionTaskExecutor;

    @Inject
    EmbeddingProcessor embeddingProcessor;

    @Inject
    QuestionProcessor questionProcessor;

    @Test
    void indexesSearchesAndAnswersWithValidatedCitations() {
        RedditPostData post = new RedditPostData(
                "phase3post",
                "PersonalFinanceNZ",
                "Graduate salary",
                "A graduate reported that the starting salary was 65k per year.",
                "graduate",
                8,
                "/r/PersonalFinanceNZ/comments/phase3post/graduate_salary/",
                "https://www.reddit.com/r/PersonalFinanceNZ/comments/phase3post/graduate_salary/",
                Instant.parse("2024-06-01T00:00:00Z"),
                0);
        when(redditClient.searchPosts(any(), any(), any(), any(), nullable(Instant.class), anyInt()))
                .thenReturn(List.of(post));
        when(redditClient.fetchComments(anyString()))
                .thenReturn(new RedditCommentThread(List.of(), true, 0));
        doNothing().when(embeddingTaskExecutor).submit(any());
        doNothing().when(questionTaskExecutor).submit(any());
        when(embeddingModel.embed(anyString(), anyList())).thenAnswer(invocation -> {
            List<String> inputs = invocation.getArgument(1);
            List<float[]> vectors = new ArrayList<>();
            for (int index = 0; index < inputs.size(); index++) {
                float[] vector = new float[768];
                vector[0] = 1.0f;
                vectors.add(vector);
            }
            return vectors;
        });

        long datasetId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "subreddit":"PersonalFinanceNZ",
                          "query":"graduate salary phase3",
                          "fromDate":"2023-01-01",
                          "maxPosts":10,
                          "includeComments":false
                        }
                        """)
                .when().post("/api/datasets")
                .then().statusCode(201)
                .body("status", equalTo("COMPLETED"))
                .extract().jsonPath().getLong("datasetId");
        long postId = given()
                .when().get("/api/datasets/{datasetId}/posts", datasetId)
                .then().statusCode(200)
                .extract().jsonPath().getLong("[0].id");

        long embeddingRunId = given()
                .contentType(ContentType.JSON)
                .body("{}")
                .when().post("/api/datasets/{datasetId}/embedding-runs", datasetId)
                .then().statusCode(202)
                .header("Location", containsString("/api/embedding-runs/"))
                .body("status", equalTo("PENDING"))
                .body("dimensions", equalTo(768))
                .extract().jsonPath().getLong("embeddingRunId");

        embeddingProcessor.process(embeddingRunId);

        given().when().get("/api/embedding-runs/{embeddingRunId}", embeddingRunId)
                .then().statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("inputSourceCount", equalTo(1))
                .body("chunkCount", greaterThanOrEqualTo(1));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "query":"What salary did the graduate report?",
                          "topK":5,
                          "minSimilarity":0.1
                        }
                        """)
                .when().post("/api/datasets/{datasetId}/semantic-search", datasetId)
                .then().statusCode(200)
                .body("embeddingRunId", equalTo((int) embeddingRunId))
                .body("results", hasSize(greaterThanOrEqualTo(1)))
                .body("results[0].sourceType", equalTo("POST"))
                .body("results[0].sourceId", equalTo((int) postId))
                .body("results[0].similarity", equalTo(1.0f));

        when(ragAnswerModel.answer(anyString(), anyString(), anyList()))
                .thenReturn(new RagAnswerCandidate(
                        true,
                        "One graduate reported a starting salary of 65k per year.",
                        List.of(new RagCitationCandidate(
                                EvidenceSourceType.POST,
                                postId,
                                "the starting salary was 65k per year",
                                "The post directly states the reported salary.")),
                        List.of("Only one salary report was retrieved.")));

        long questionId = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "question":"What salary did the graduate report?",
                          "topK":5
                        }
                        """)
                .when().post("/api/datasets/{datasetId}/questions", datasetId)
                .then().statusCode(202)
                .header("Location", containsString("/api/questions/"))
                .body("status", equalTo("PENDING"))
                .extract().jsonPath().getLong("questionId");

        questionProcessor.process(questionId);

        given().when().get("/api/questions/{questionId}", questionId)
                .then().statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("answerable", equalTo(true))
                .body("citationCount", equalTo(1))
                .body("citations", hasSize(1))
                .body("citations[0].sourceType", equalTo("POST"))
                .body("citations[0].sourceId", equalTo((int) postId))
                .body("limitations", hasSize(greaterThanOrEqualTo(4)));
    }
}
