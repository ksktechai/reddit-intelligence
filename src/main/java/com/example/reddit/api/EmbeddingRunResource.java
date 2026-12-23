package com.example.reddit.api;

import com.example.reddit.embedding.EmbeddingService;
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

@Path("/api/embedding-runs")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Embeddings", description = "Index dataset sources and validated claims for semantic retrieval.")
public class EmbeddingRunResource {
    private final EmbeddingService embeddingService;

    @Inject
    public EmbeddingRunResource(EmbeddingService embeddingService) {
        this.embeddingService = embeddingService;
    }

    @GET
    @Path("/{embeddingRunId}")
    @Operation(
            operationId = "getEmbeddingRun",
            summary = "Get dataset indexing status",
            description = "Polls an asynchronous embedding run. Completed responses include the number of source "
                    + "documents and vector chunks made available to semantic search.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "The embedding-run status was returned."),
            @APIResponse(responseCode = "404", description = "No embedding run exists with the supplied ID.")
    })
    public EmbeddingRunResponse get(
            @Parameter(description = "Embedding-run ID returned by the start endpoint.", example = "1", required = true)
            @PathParam("embeddingRunId") long embeddingRunId) {
        return embeddingService.get(embeddingRunId);
    }
}
