package com.example.reddit.api;

import com.example.reddit.thread.RedditThreadService;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Path("/api/reddit/threads")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Reddit Threads", description = "Fetch one Reddit post and its comments live from Crawlora, "
        + "without storing anything.")
public class RedditThreadResource {
    private final RedditThreadService threadService;

    @Inject
    public RedditThreadResource(RedditThreadService threadService) {
        this.threadService = threadService;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(
            operationId = "fetchRedditThread",
            summary = "Fetch a Reddit post and its comments",
            description = "Resolves the post from postId or url and returns the post with its comment tree. "
                    + "Nothing is stored. In full mode every comment sort order is fetched and merged, which "
                    + "takes about 6 rate-limited Crawlora calls (over a minute on the free tier). Crawlora "
                    + "cannot load replies behind 'load more', so check coverage for what is missing.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "The post and the comments Crawlora returned.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = RedditThreadResponse.class))),
            @APIResponse(responseCode = "400", description = "Missing or invalid postId, url or mode."),
            @APIResponse(responseCode = "404", description = "The post does not exist or was removed."),
            @APIResponse(responseCode = "422", description = "A share link that Reddit would not resolve."),
            @APIResponse(responseCode = "502", description = "Crawlora failed after retries.")
    })
    public RedditThreadResponse fetch(@NotNull @Valid RedditThreadRequest request) {
        return threadService.fetch(request);
    }

    @GET
    @Path("/{postId}")
    @Operation(
            operationId = "getRedditThread",
            summary = "Fetch a Reddit post and its comments by post ID",
            description = "Same as the POST form, for a known post ID.")
    @APIResponses({
            @APIResponse(responseCode = "200", description = "The post and the comments Crawlora returned.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = RedditThreadResponse.class))),
            @APIResponse(responseCode = "400", description = "Invalid postId or mode."),
            @APIResponse(responseCode = "404", description = "The post does not exist or was removed."),
            @APIResponse(responseCode = "502", description = "Crawlora failed after retries.")
    })
    public RedditThreadResponse get(
            @Parameter(description = "Reddit post ID.", example = "1yn5uqs", required = true)
            @PathParam("postId") String postId,
            @Parameter(description = "full or quick.", example = "full")
            @QueryParam("mode") @DefaultValue("full")
            @Pattern(regexp = "full|quick", message = "must be full or quick") String mode) {
        return threadService.fetch(new RedditThreadRequest(postId, null, mode));
    }
}
