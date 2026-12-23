package com.example.reddit.api;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(name = "RedditThreadComment", description = "One comment with its replies nested beneath it.")
public record RedditThreadCommentResponse(
        String redditId,
        @Schema(description = "Reddit ID of the parent comment; null for a top-level comment. Set but absent "
                + "from the tree when the parent was not returned.")
        String parentRedditId,
        int depth,
        String author,
        @Schema(description = "True when the comment was written by the post's author.") boolean isOp,
        String body,
        int score,
        Instant createdAt,
        boolean deleted,
        List<RedditThreadCommentResponse> replies) {
}
