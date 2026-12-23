package com.example.reddit.thread;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RedditPostReferenceResolverTest {

    private final RedditPostReferenceResolver resolver = new RedditPostReferenceResolver() {
        @Override
        Optional<String> redirectLocation(URI shareLink) {
            return shareLink.getPath().endsWith("/s/good")
                    ? Optional.of("https://www.reddit.com/r/Daytrading/comments/1yn5uqs/slug/?share_id=x")
                    : Optional.empty();
        }
    };

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.reddit.com/r/Daytrading/comments/1yn5uqs/completed_100_days_of_trading_the_iwm_opening/",
            "https://old.reddit.com/r/Daytrading/comments/1yn5uqs",
            "reddit.com/r/Daytrading/comments/1yn5uqs/slug/abc1234/?context=3",
            "https://www.reddit.com/comments/1yn5uqs/",
            "https://redd.it/1yn5uqs",
            "https://www.reddit.com/r/Daytrading/s/good",
            "1yn5uqs",
            "t3_1YN5UQS"
    })
    void resolvesUrlForms(String url) {
        assertEquals("1yn5uqs", resolver.resolve(null, url));
    }

    @Test
    void resolvesPostId() {
        assertEquals("1yn5uqs", resolver.resolve(" 1yn5uqs ", null));
        assertEquals("1yn5uqs", resolver.resolve("t3_1yn5uqs", ""));
    }

    @Test
    void requiresExactlyOneReference() {
        assertEquals(400, status(() -> resolver.resolve(null, null)));
        assertEquals(400, status(() -> resolver.resolve("1yn5uqs", "https://redd.it/1yn5uqs")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/r/Daytrading/comments/1yn5uqs/",
            "https://www.reddit.com/r/Daytrading/",
            "not a url at all"
    })
    void rejectsInvalidUrls(String url) {
        assertEquals(400, status(() -> resolver.resolve(null, url)));
    }

    @Test
    void rejectsInvalidPostId() {
        assertEquals(400, status(() -> resolver.resolve("bad id!", null)));
    }

    @Test
    void unresolvableShareLinkIsUnprocessable() {
        assertEquals(422, status(() -> resolver.resolve(null, "https://www.reddit.com/r/Daytrading/s/blocked")));
    }

    private static int status(Runnable call) {
        return assertThrows(ThreadRequestException.class, call::run).getResponse().getStatus();
    }
}
