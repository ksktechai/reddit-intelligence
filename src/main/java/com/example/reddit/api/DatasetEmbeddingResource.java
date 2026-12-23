package com.example.reddit.api;

import com.example.reddit.embedding.EmbeddingService;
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

@Path("/api/datasets/{datasetId}/embedding-runs")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Embeddings", description = "Index dataset sources and validated claims for semantic retrieval.")
public class DatasetEmbeddingResource {
    private final EmbeddingService embeddingService;

    @Inject
    public DatasetEmbeddingResource(EmbeddingService embeddingService) {
        this.embeddingService = embeddingService;
    }

    @POST
    @Operation(
            operationId = "startDatasetEmbeddingRun",
            summary = "Start dataset indexing",
            description = "Queues asynchronous embedding of the dataset's posts and usable comments. Validated "
                    + "claims from the requested analysis, or the latest completed analysis, are included when "
                    + "available. Only one active embedding run is allowed per dataset.")
    @APIResponses({
            @APIResponse(
                    responseCode = "202",
                    description = "The embedding run was created and queued.",
                    headers = @Header(
                            name = "Location",
                            description = "Absolute URL used to poll this embedding run.",
                            schema = @Schema(type = org.eclipse.microprofile.openapi.annotations.enums.SchemaType.STRING)),
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = EmbeddingRunResponse.class))),
            @APIResponse(responseCode = "400", description = "The request, model dimensions, or selected analysis is invalid."),
            @APIResponse(responseCode = "404", description = "The dataset or selected analysis does not exist."),
            @APIResponse(responseCode = "409", description = "The dataset or analysis is incomplete, or indexing is already active.")
    })
    public Response start(
            @Parameter(description = "Internal ID of the completed dataset to index.", example = "51", required = true)
            @PathParam("datasetId") long datasetId,
            @RequestBody(
                    description = "Optional analysis and embedding-model override. Send an empty object for defaults.",
                    required = false)
            @Valid CreateEmbeddingRunRequest request,
            @Context UriInfo uriInfo) {
        EmbeddingRunResponse run = embeddingService.start(datasetId, request);
        URI location = uriInfo.getBaseUriBuilder()
                .path("api/embedding-runs/{embeddingRunId}")
                .build(run.embeddingRunId());
        return Response.accepted(run).location(location).build();
    }

    @GET
    @Operation(
            operationId = "listDatasetEmbeddingRuns",
            summary = "List dataset indexing runs",
            description = "Returns embedding-run history for the dataset, newest first, including model provenance, "
                    + "lifecycle state, source counts, chunk counts, and failures.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "Embedding-run summaries were returned."),
            @APIResponse(responseCode = "404", description = "No dataset exists with the supplied ID.")
    })
    public List<EmbeddingRunResponse> list(
            @Parameter(description = "Internal dataset ID.", example = "51", required = true)
            @PathParam("datasetId") long datasetId) {
        return embeddingService.listForDataset(datasetId);
    }
}
