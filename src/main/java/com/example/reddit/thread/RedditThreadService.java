package com.example.reddit.thread;

import com.example.reddit.api.RedditThreadCommentResponse;
import com.example.reddit.api.RedditThreadCoverageResponse;
import com.example.reddit.api.RedditThreadPostResponse;
import com.example.reddit.api.RedditThreadRequest;
import com.example.reddit.api.RedditThreadResponse;
import com.example.reddit.reddit.RedditClient;
import com.example.reddit.reddit.RedditClientException;
import com.example.reddit.reddit.RedditThreadComment;
import com.example.reddit.reddit.RedditThreadPage;
import com.example.reddit.reddit.RedditThreadPost;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/**
 * Fetches a Reddit post and as many of its comments as Crawlora can return, without storing
 * anything. Crawlora scrapes the Reddit page, so each call returns only the first ~25 comments
 * for one sort order; "full" mode fetches every sort order and merges them by comment ID.
 */
@ApplicationScoped
public class RedditThreadService {
    private static final Logger LOG = Logger.getLogger(RedditThreadService.class);

    static final List<String> FULL_SORTS = List.of("confidence", "top", "new", "old", "qa", "controversial");
    static final List<String> QUICK_SORTS = List.of("confidence");

    private static final Comparator<RedditThreadComment> OLDEST_FIRST = Comparator.comparing(
            RedditThreadComment::createdAt, Comparator.nullsLast(Comparator.naturalOrder()));

    private final RedditClient redditClient;
    private final RedditPostReferenceResolver resolver;

    @Inject
    public RedditThreadService(RedditClient redditClient, RedditPostReferenceResolver resolver) {
        this.redditClient = redditClient;
        this.resolver = resolver;
    }

    public RedditThreadResponse fetch(RedditThreadRequest request) {
        String postId = resolver.resolve(request.postId(), request.url());
        List<String> sorts = "quick".equals(request.mode()) ? QUICK_SORTS : FULL_SORTS;
        LOG.infof("Fetching Reddit thread postId=%s mode=%s sorts=%d", postId, request.mode(), sorts.size());

        RedditThreadPost post = null;
        Map<String, RedditThreadComment> merged = new LinkedHashMap<>();
        List<String> fetched = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        RedditClientException lastFailure = null;

        for (String sort : sorts) {
            try {
                RedditThreadPage page = redditClient.fetchThreadPage(postId, sort);
                if (post == null) {
                    post = page.post();
                }
                int before = merged.size();
                page.comments().forEach(comment -> merged.putIfAbsent(comment.redditId(), comment));
                fetched.add(sort);
                LOG.infof("Reddit thread page postId=%s sort=%s returned=%d new=%d total=%d",
                        postId, sort, page.comments().size(), merged.size() - before, merged.size());
            } catch (RedditClientException exception) {
                if (exception.httpStatus() == 404 && post == null) {
                    throw new ThreadRequestException(404,
                            "Reddit post " + postId + " was not found or is no longer available.");
                }
                LOG.warnf("Reddit thread page failed postId=%s sort=%s: %s",
                        postId, sort, exception.getMessage());
                lastFailure = exception;
                if (exception.blocksFurtherCalls()) {
                    // The remaining sort orders would be refused too, so report them without calling.
                    failed.addAll(sorts.subList(sorts.indexOf(sort), sorts.size()));
                    break;
                }
                failed.add(sort);
            }
        }
        if (post == null) {
            throw new ThreadRequestException(502, "Crawlora could not return post " + postId
                    + (lastFailure == null ? "." : ": " + lastFailure.getMessage()));
        }
        return toResponse(post, merged, fetched, failed);
    }

    static RedditThreadResponse toResponse(
            RedditThreadPost post,
            Map<String, RedditThreadComment> merged,
            List<String> fetched,
            List<String> failed) {
        Map<String, List<RedditThreadComment>> children = new HashMap<>();
        List<RedditThreadComment> roots = new ArrayList<>();
        for (RedditThreadComment comment : merged.values()) {
            String parent = comment.parentRedditId();
            if (parent != null && merged.containsKey(parent) && !inCycle(comment.redditId(), merged)) {
                children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(comment);
            } else {
                roots.add(comment);
            }
        }
        children.values().forEach(list -> list.sort(OLDEST_FIRST));

        String opAuthor = post.author();
        List<RedditThreadCommentResponse> tree = roots.stream()
                .map(root -> toNode(root, 0, children, opAuthor, new HashSet<>()))
                .toList();

        int returned = merged.size();
        int reported = post.commentCountReported();
        boolean complete = returned >= reported;
        String note = complete
                ? "All reported comments were returned."
                : "Crawlora returns only the comments Reddit's page loads first (about 25 per sort order), "
                        + "so replies behind 'load more' are missing. Comments whose parent was not returned "
                        + "appear at the top level with parentRedditId set.";
        RedditThreadCoverageResponse coverage = new RedditThreadCoverageResponse(
                returned, reported, complete, List.copyOf(fetched), List.copyOf(failed), note);

        RedditThreadPostResponse postResponse = new RedditThreadPostResponse(
                post.redditId(), post.subreddit(), post.title(), post.body(), post.author(), post.score(),
                post.upvoteRatio(), post.flair(), reported, post.createdAt(), post.url());
        return new RedditThreadResponse(postResponse, coverage, Instant.now(), tree);
    }

    /** True when following parent links from this comment leads back to it. */
    private static boolean inCycle(String id, Map<String, RedditThreadComment> merged) {
        Set<String> seen = new HashSet<>();
        String current = merged.get(id).parentRedditId();
        while (current != null && merged.containsKey(current) && seen.add(current)) {
            if (current.equals(id)) {
                return true;
            }
            current = merged.get(current).parentRedditId();
        }
        return false;
    }

    private static RedditThreadCommentResponse toNode(
            RedditThreadComment comment,
            int depth,
            Map<String, List<RedditThreadComment>> children,
            String opAuthor,
            Set<String> path) {
        path.add(comment.redditId());
        List<RedditThreadCommentResponse> replies = children.getOrDefault(comment.redditId(), List.of()).stream()
                .filter(child -> !path.contains(child.redditId()))
                .map(child -> toNode(child, depth + 1, children, opAuthor, path))
                .toList();
        path.remove(comment.redditId());
        boolean isOp = opAuthor != null && opAuthor.equals(comment.author());
        return new RedditThreadCommentResponse(
                comment.redditId(), comment.parentRedditId(), depth, comment.author(), isOp,
                comment.body(), comment.score(), comment.createdAt(), comment.deleted(), replies);
    }
}
