package com.example.reddit.api;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import java.util.List;

@Schema(name = "RedditThreadCoverage", description = "How much of the thread was retrieved.")
public record RedditThreadCoverageResponse(
        int commentsReturned,
        int commentCountReported,
        @Schema(description = "True when commentsReturned reaches the reported count.") boolean complete,
        List<String> sortsFetched,
        @Schema(description = "Sort orders whose Crawlora call failed; their comments are missing.")
        List<String> sortsFailed,
        String note) {
}
