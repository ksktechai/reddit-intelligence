package com.example.reddit.reddit;

import com.example.reddit.config.CrawloraConfig;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.util.*;

@ApplicationScoped
public class CrawloraRedditClient implements RedditClient {
    private static final Logger LOG = Logger.getLogger(CrawloraRedditClient.class);
    private static final int SEARCH_PAGE_LIMIT = 100;
    private static final long MAX_RETRY_DELAY_MS = 60_000L;

    private final CrawloraApi api;
    private final CrawloraResponseParser parser;
    private final CrawloraConfig config;
    private final CrawloraRequestPacer pacer;

    private static final Set<String> EXHAUSTED_MARKERS = Set.of(
            "reddit rss parser found no entries",
            "reddit search results not found");

    @Inject
    public CrawloraRedditClient(
            @RestClient CrawloraApi api,
            CrawloraResponseParser parser,
            CrawloraConfig config,
            CrawloraRequestPacer pacer) {
        this.api = api;
        this.parser = parser;
        this.config = config;
        this.pacer = pacer;
    }

    @Override
    public List<RedditPostData> searchPosts(
            String subreddit,
            String query,
            String sort,
            String timeRange,
            Instant createdAtOrAfter,
            int maxPosts) {
        String apiKey = requiredApiKey();
        Map<String, RedditPostData> uniquePosts = new LinkedHashMap<>();
        Set<String> seenPostIds = new HashSet<>();
        Set<String> seenCursors = new HashSet<>();
        String after = null;

        do {
            int limit = Math.min(SEARCH_PAGE_LIMIT, maxPosts - uniquePosts.size());
            String cursor = after;
            JsonNode json;
            try {
                json = execute(
                        () -> api.search(query, subreddit, sort, timeRange, limit, cursor, apiKey),
                        "search subreddit=" + subreddit);
            } catch (CrawloraSearchExhaustedException exception) {
                LOG.infof(
                        "Stopping Crawlora search because the provider reported no RSS entries "
                                + "subreddit=%s cursor=%s postsCollected=%d",
                        subreddit,
                        cursor,
                        uniquePosts.size());
                break;
            }
            CrawloraSearchPage page = parser.parseSearch(json);
            int previousSeenCount = seenPostIds.size();
            for (RedditPostData post : page.posts()) {
                seenPostIds.add(post.redditId());
                if (isOnOrAfter(post, createdAtOrAfter)) {
                    uniquePosts.putIfAbsent(post.redditId(), post);
                }
            }
            after = page.after();
            if (page.posts().size() < limit) {
                LOG.infof("Stopping Crawlora pagination: short page subreddit=%s requested=%d received=%d",
                        subreddit, limit, page.posts().size());
                break;
            }
            if (seenPostIds.size() == previousSeenCount) {
                LOG.warnf("Stopping Crawlora pagination after a page added no new posts subreddit=%s",
                        subreddit);
                break;
            }
            if (after != null && !seenCursors.add(after)) {
                LOG.warnf("Stopping Crawlora pagination after repeated cursor subreddit=%s cursor=%s",
                        subreddit, after);
                break;
            }
        } while (after != null && uniquePosts.size() < maxPosts);

        List<RedditPostData> result = new ArrayList<>(uniquePosts.values());
        return result.size() <= maxPosts
                ? List.copyOf(result)
                : List.copyOf(result.subList(0, maxPosts));
    }

    private static boolean isOnOrAfter(RedditPostData post, Instant createdAtOrAfter) {
        return createdAtOrAfter == null
                || post.createdAt() != null && !post.createdAt().isBefore(createdAtOrAfter);
    }

    @Override
    public RedditCommentThread fetchComments(String postRedditId) {
        String apiKey = requiredApiKey();
        int limit = config.commentsLimit();
        if (limit < 1 || limit > 100) {
            throw new RedditClientException("crawlora.comments-limit must be between 1 and 100");
        }
        JsonNode json = execute(
                () -> api.comments(postRedditId, "confidence", limit, apiKey),
                "comments postId=" + postRedditId);
        return parser.parseComments(json, limit);
    }

    @Override
    public RedditThreadPage fetchThreadPage(String postRedditId, String sort) {
        String apiKey = requiredApiKey();
        int limit = config.commentsLimit();
        if (limit < 1 || limit > 100) {
            throw new RedditClientException("crawlora.comments-limit must be between 1 and 100");
        }
        JsonNode json = execute(
                () -> api.comments(postRedditId, sort, limit, apiKey),
                "comments postId=" + postRedditId + " sort=" + sort);
        return parser.parseThread(json);
    }

    private String requiredApiKey() {
        return config.apiKey()
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .orElseThrow(() -> new RedditClientException(
                        "Crawlora API key is not configured; set CRAWLORA_API_KEY"));
    }

    private JsonNode execute(ResponseCall call, String operation) {
        int maxRetries = Math.max(0, config.maxRetries());
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            pacer.awaitTurn(operation);
            try (Response response = call.invoke()) {
                int status = response.getStatus();
                if (status >= 200 && status < 300) {
                    return response.readEntity(JsonNode.class);
                }
                boolean retryable = status == 429 || status >= 500;
                LOG.warnf("Crawlora HTTP failure operation=\"%s\" status=%d attempt=%d retryable=%s",
                        operation, status, attempt + 1, retryable);
                if ((status == 503 || status == 404) && isExhaustedSearchResponse(response)) {
                    throw new CrawloraSearchExhaustedException();
                }
                if (status == 401 || status == 402) {
                    throw new RedditClientException(accountFailureMessage(response, status), status);
                }
                if (!retryable || attempt == maxRetries) {
                    throw new RedditClientException(
                            "Crawlora request failed for " + operation + " with HTTP " + status, status);
                }
                long delay = retryDelay(response, status, attempt);
                LOG.warnf("Crawlora retry scheduled operation=\"%s\" status=%d retryDelayMs=%d",
                        operation, status, delay);
                sleep(delay, operation);
            } catch (ProcessingException exception) {
                LOG.warnf(exception, "Crawlora transport failure operation=\"%s\" attempt=%d",
                        operation, attempt + 1);
                if (attempt == maxRetries) {
                    throw new RedditClientException("Crawlora request failed for " + operation, exception);
                }
                sleep(backoff(attempt), operation);
            }
        }
        throw new RedditClientException("Crawlora request failed for " + operation);
    }

    /** Explains a rejected key (401) or used-up credits (402) using the provider's own message. */
    private static String accountFailureMessage(Response response, int status) {
        String summary = status == 401
                ? "Crawlora rejected the API key (HTTP 401); check CRAWLORA_API_KEY"
                : "Crawlora credits are used up (HTTP 402)";
        JsonNode body = null;
        try {
            body = response.readEntity(JsonNode.class);
        } catch (ProcessingException | IllegalStateException exception) {
            LOG.debugf(exception, "Could not read the Crawlora error body status=%d", status);
        }
        if (body == null) {
            return summary;
        }
        JsonNode data = body.path("data");
        String detail = data.isTextual() ? data.asText() : data.path("message").asText("");
        return detail.isBlank() ? summary : summary + ": " + detail;
    }

    private static boolean isExhaustedSearchResponse(Response response) {
        JsonNode body = response.readEntity(JsonNode.class);
        if (body == null) {
            return false;
        }
        String detail = body.path("data").asText("").toLowerCase(Locale.ROOT);
        return EXHAUSTED_MARKERS.stream().anyMatch(detail::contains);
    }

    private long retryDelay(Response response, int status, int attempt) {
        String header = response.getHeaderString("Retry-After");
        if (header == null) {
            return status == 429
                    ? Math.min(Math.max(0L, config.rateLimitRetryDelay()), MAX_RETRY_DELAY_MS)
                    : backoff(attempt);
        }
        try {
            return Math.min(Math.max(0L, Long.parseLong(header)) * 1_000L, MAX_RETRY_DELAY_MS);
        } catch (NumberFormatException ignored) {
            return backoff(attempt);
        }
    }

    private long backoff(int attempt) {
        long base = Math.max(0L, config.retryDelay());
        int shift = Math.min(attempt, 16);
        if (base > (MAX_RETRY_DELAY_MS >> shift)) {
            return MAX_RETRY_DELAY_MS;
        }
        return Math.min(base << shift, MAX_RETRY_DELAY_MS);
    }

    private static void sleep(long milliseconds, String operation) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RedditClientException(
                    "Interrupted while waiting to retry Crawlora " + operation, exception);
        }
    }

    @FunctionalInterface
    private interface ResponseCall {
        Response invoke();
    }

    private static final class CrawloraSearchExhaustedException extends RuntimeException {
    }
}
