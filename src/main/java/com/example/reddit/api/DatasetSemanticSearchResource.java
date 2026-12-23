package com.example.reddit.api;

import com.example.reddit.embedding.SemanticSearchService;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/datasets/{datasetId}/semantic-search")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Semantic Search", description = "Retrieve dataset sources by semantic similarity.")
public class DatasetSemanticSearchResource {
    private final SemanticSearchService searchService;

    @Inject
    public DatasetSemanticSearchResource(SemanticSearchService searchService) {
        this.searchService = searchService;
    }

    @POST
    @Operation(
            operationId = "searchDatasetSemantically",
            summary = "Search an indexed dataset",
            description = "Embeds a natural-language query and performs cosine-similarity search over posts, "
                    + "comments, and validated claims belonging to the dataset. A completed embedding run is "
                    + "required, and results never cross dataset boundaries.")
    @APIResponses({
            @APIResponse(
                    responseCode = "200",
                    description = "Ranked semantic matches were returned.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = SemanticSearchResponse.class))),
            @APIResponse(responseCode = "400", description = "The query, filters, or selected run is invalid."),
            @APIResponse(responseCode = "404", description = "The selected analysis does not exist."),
            @APIResponse(responseCode = "409", description = "The dataset has no completed embedding run.")
    })
    public SemanticSearchResponse search(
            @Parameter(description = "Internal ID of the indexed dataset.", example = "51", required = true)
            @PathParam("datasetId") long datasetId,
            @RequestBody(description = "Query and optional retrieval controls.", required = true)
            @Valid SemanticSearchRequest request) {
        return searchService.search(datasetId, request);
    }
}
