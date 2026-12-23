package com.example.reddit.api;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.time.Instant;

@Schema(name = "RedditThreadPost", description = "The Reddit post, as Crawlora returned it.")
public record RedditThreadPostResponse(
        String redditId,
        String subreddit,
        String title,
        @Schema(description = "The post's selftext (markdown).") String body,
        String author,
        int score,
        Double upvoteRatio,
        String flair,
        @Schema(description = "Comment count Reddit reports for the post.") int commentCountReported,
        Instant createdAt,
        String url) {
}
