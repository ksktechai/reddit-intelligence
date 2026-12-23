package com.example.reddit.api;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "RedditThreadRequest",
        description = "Which Reddit post to fetch. Send exactly one of postId or url.")
public record RedditThreadRequest(
        @Schema(description = "Reddit post ID: the segment after /comments/ in a post URL.", example = "1yn5uqs")
        @Size(max = 20)
        String postId,

        @Schema(description = "A Reddit post URL (/r/{sub}/comments/{postId}/...), a redd.it link, or a "
                + "share link (/r/{sub}/s/{token}). Share links only work when Reddit answers the redirect.",
                example = "https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/")
        @Size(max = 2000)
        String url,

        @Schema(description = "full: fetch every comment sort order and merge them for the most comments "
                + "(about 6 Crawlora calls). quick: one call, about 25 comments.",
                example = "full", defaultValue = "full")
        @Pattern(regexp = "full|quick", message = "must be full or quick")
        String mode) {

    public RedditThreadRequest {
        mode = mode == null || mode.isBlank() ? "full" : mode.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
