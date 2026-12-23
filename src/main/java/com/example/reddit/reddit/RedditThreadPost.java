package com.example.reddit.reddit;

import java.time.Instant;

/** A Reddit post as returned alongside its comments by Crawlora's comments endpoint. */
public record RedditThreadPost(
        String redditId,
        String subreddit,
        String title,
        String body,
        String author,
        int score,
        Double upvoteRatio,
        String flair,
        int commentCountReported,
        Instant createdAt,
        String url) {
}
