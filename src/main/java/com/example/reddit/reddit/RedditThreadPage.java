package com.example.reddit.reddit;

import java.util.List;

/** The post and the comments one Crawlora comments call returned for one sort order. */
public record RedditThreadPage(RedditThreadPost post, List<RedditThreadComment> comments) {

    public RedditThreadPage {
        comments = comments == null ? List.of() : List.copyOf(comments);
    }
}
