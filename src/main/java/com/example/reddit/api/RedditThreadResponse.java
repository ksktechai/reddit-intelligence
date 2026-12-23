package com.example.reddit.api;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(name = "RedditThread", description = "A Reddit post and its comment tree, fetched live from Crawlora. "
        + "Nothing is stored.")
public record RedditThreadResponse(
        RedditThreadPostResponse post,
        RedditThreadCoverageResponse coverage,
        Instant fetchedAt,
        @Schema(description = "Top-level comments, best first; replies nested, oldest first.")
        List<RedditThreadCommentResponse> comments) {
}
