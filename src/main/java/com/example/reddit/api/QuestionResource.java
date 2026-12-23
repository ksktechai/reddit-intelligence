package com.example.reddit.api;

import com.example.reddit.rag.QuestionService;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/questions")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Grounded Questions", description = "Ask asynchronous, citation-grounded questions about indexed datasets.")
public class QuestionResource {
    private final QuestionService questionService;

    @Inject
    public QuestionResource(QuestionService questionService) {
        this.questionService = questionService;
    }

    @GET
    @Path("/{questionId}")
    @Operation(
            operationId = "getQuestion",
            summary = "Get a grounded answer",
            description = "Polls one asynchronous question. Completed responses contain the bounded answer, an "
                    + "answerable flag, mandatory research limitations, and citations validated against stored Reddit text.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Question status and available answer were returned."),
            @APIResponse(responseCode = "404", description = "No question exists with the supplied ID.")
    })
    public QuestionResponse get(
            @Parameter(description = "Question ID returned by the start endpoint.", example = "1", required = true)
            @PathParam("questionId") long questionId) {
        return questionService.get(questionId);
    }
}
