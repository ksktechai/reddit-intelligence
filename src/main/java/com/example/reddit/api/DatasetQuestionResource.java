package com.example.reddit.api;

import com.example.reddit.rag.QuestionService;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import java.net.URI;
import java.util.List;

@Path("/api/datasets/{datasetId}/questions")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Grounded Questions", description = "Ask asynchronous, citation-grounded questions about indexed datasets.")
public class DatasetQuestionResource {
    private final QuestionService questionService;

    @Inject
    public DatasetQuestionResource(QuestionService questionService) {
        this.questionService = questionService;
    }

    @POST
    @Operation(
            operationId = "askDatasetQuestion",
            summary = "Ask a grounded dataset question",
            description = "Queues an asynchronous RAG answer using semantic matches from one completed embedding "
                    + "run. The answer model receives only retrieved dataset sources, and every persisted citation "
                    + "must use a known source ID and a verbatim stored excerpt.")
    @APIResponses({
            @APIResponse(
                    responseCode = "202",
                    description = "The question was created and queued.",
                    headers = @Header(
                            name = "Location",
                            description = "Absolute URL used to poll this question.",
                            schema = @Schema(type = org.eclipse.microprofile.openapi.annotations.enums.SchemaType.STRING)),
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = QuestionResponse.class))),
            @APIResponse(responseCode = "400", description = "The question, retrieval limit, model, or selected run is invalid."),
            @APIResponse(responseCode = "404", description = "No dataset exists with the supplied ID."),
            @APIResponse(responseCode = "409", description = "No completed embedding run exists, or another question is active.")
    })
    public Response start(
            @Parameter(description = "Internal ID of the indexed dataset.", example = "51", required = true)
            @PathParam("datasetId") long datasetId,
            @RequestBody(description = "Question and optional retrieval/model overrides.", required = true)
            @Valid CreateQuestionRequest request,
            @Context UriInfo uriInfo) {
        QuestionResponse question = questionService.start(datasetId, request);
        URI location = uriInfo.getBaseUriBuilder()
                .path("api/questions/{questionId}")
                .build(question.questionId());
        return Response.accepted(question).location(location).build();
    }

    @GET
    @Operation(
            operationId = "listDatasetQuestions",
            summary = "List dataset questions",
            description = "Returns persisted grounded-question history for the dataset, newest first, including "
                    + "lifecycle status, answers, limitations, and validated citations.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Question history was returned."),
            @APIResponse(responseCode = "404", description = "No dataset exists with the supplied ID.")
    })
    public List<QuestionResponse> list(
            @Parameter(description = "Internal dataset ID.", example = "51", required = true)
            @PathParam("datasetId") long datasetId) {
        return questionService.listForDataset(datasetId);
    }
}
