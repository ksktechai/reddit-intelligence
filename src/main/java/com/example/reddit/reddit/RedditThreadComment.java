package com.example.reddit.reddit;

import java.time.Instant;

/** One comment from a Crawlora comments response, flat: the tree is rebuilt from parentRedditId. */
public record RedditThreadComment(
        String redditId,
        String parentRedditId,
        String author,
        String body,
        int score,
        Instant createdAt,
        boolean deleted) {
}
