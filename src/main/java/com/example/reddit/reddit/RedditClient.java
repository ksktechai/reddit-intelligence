package com.example.reddit.reddit;

import java.time.Instant;
import java.util.List;

public interface RedditClient {

    List<RedditPostData> searchPosts(
            String subreddit,
            String query,
            String sort,
            String timeRange,
            Instant createdAtOrAfter,
            int maxPosts);

    RedditCommentThread fetchComments(String postRedditId);

    /** Fetches a post and the comments Reddit's page shows for one sort order. */
    RedditThreadPage fetchThreadPage(String postRedditId, String sort);
}
