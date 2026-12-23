package com.example.reddit.thread;

import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what a user pastes (a post ID, a post URL, a redd.it link or a share link) into a
 * Reddit post ID.
 */
@ApplicationScoped
public class RedditPostReferenceResolver {
    private static final Logger LOG = Logger.getLogger(RedditPostReferenceResolver.class);

    static final Pattern POST_ID = Pattern.compile("^(?:t3_)?([a-z0-9]{4,12})$");
    private static final Pattern REDDIT_HOST = Pattern.compile("^(?:[a-z]+\\.)?reddit\\.com$");
    private static final Pattern COMMENTS_PATH =
            Pattern.compile("^(?:/r/[A-Za-z0-9_]+)?/comments/([A-Za-z0-9]{4,12})(?:/.*)?$");
    private static final Pattern SHARE_PATH = Pattern.compile("^/r/[A-Za-z0-9_]+/s/[A-Za-z0-9]+/?$");
    private static final Pattern SHORT_PATH = Pattern.compile("^/([A-Za-z0-9]{4,12})/?$");

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** Returns the post ID, or throws {@link ThreadRequestException} explaining why it can't. */
    public String resolve(String postId, String url) {
        boolean hasId = postId != null && !postId.isBlank();
        boolean hasUrl = url != null && !url.isBlank();
        if (hasId == hasUrl) {
            throw ThreadRequestException.badRequest("Provide exactly one of postId or url.");
        }
        if (hasId) {
            return normalizeId(postId.trim())
                    .orElseThrow(() -> ThreadRequestException.badRequest(
                            "postId must be a Reddit post ID such as 1yn5uqs."));
        }
        return fromUrl(url.trim());
    }

    String fromUrl(String raw) {
        Optional<String> bareId = normalizeId(raw);
        if (bareId.isPresent()) {
            return bareId.get();
        }
        URI uri = parse(raw);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();

        if ("redd.it".equals(host)) {
            Matcher shortLink = SHORT_PATH.matcher(path);
            if (shortLink.matches()) {
                return shortLink.group(1).toLowerCase(Locale.ROOT);
            }
        } else if (REDDIT_HOST.matcher(host).matches()) {
            Matcher comments = COMMENTS_PATH.matcher(path);
            if (comments.matches()) {
                return comments.group(1).toLowerCase(Locale.ROOT);
            }
            if (SHARE_PATH.matcher(path).matches()) {
                return resolveShareLink(uri);
            }
        } else {
            throw ThreadRequestException.badRequest("url must be a reddit.com or redd.it link.");
        }
        throw ThreadRequestException.badRequest(
                "url must be a Reddit post link such as https://www.reddit.com/r/{sub}/comments/{postId}/...");
    }

    private String resolveShareLink(URI shareLink) {
        Optional<String> location = redirectLocation(shareLink);
        if (location.isPresent()) {
            try {
                URI target = shareLink.resolve(location.get());
                Matcher comments = COMMENTS_PATH.matcher(target.getPath() == null ? "" : target.getPath());
                if (comments.matches()) {
                    return comments.group(1).toLowerCase(Locale.ROOT);
                }
            } catch (IllegalArgumentException exception) {
                LOG.debugf("Unusable share-link redirect location=%s", location.get());
            }
        }
        throw ThreadRequestException.unprocessable(
                "Reddit would not resolve this share link. Open it in a browser and send the full URL "
                        + "(it contains /comments/{postId}/), or send the postId.");
    }

    /** Asks Reddit where a share link points, without following the redirect. */
    Optional<String> redirectLocation(URI shareLink) {
        HttpRequest request = HttpRequest.newBuilder(shareLink)
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Mozilla/5.0 (compatible; reddit-intelligence)")
                .GET()
                .build();
        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            LOG.infof("Reddit share link lookup status=%d", status);
            return status >= 300 && status < 400
                    ? response.headers().firstValue("location")
                    : Optional.empty();
        } catch (IOException exception) {
            LOG.warnf("Reddit share link lookup failed: %s", exception.getMessage());
            return Optional.empty();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static Optional<String> normalizeId(String value) {
        Matcher matcher = POST_ID.matcher(value.toLowerCase(Locale.ROOT));
        return matcher.matches() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private static URI parse(String raw) {
        String candidate = raw.contains("://") ? raw : "https://" + raw;
        try {
            URI uri = new URI(candidate);
            if (uri.getHost() == null) {
                throw ThreadRequestException.badRequest("url is not a valid link.");
            }
            return uri;
        } catch (URISyntaxException exception) {
            throw ThreadRequestException.badRequest("url is not a valid link.");
        }
    }
}
