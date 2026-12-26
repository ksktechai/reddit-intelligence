package com.example.reddit.thread;

import com.example.reddit.api.RedditThreadCommentResponse;
import com.example.reddit.api.RedditThreadRequest;
import com.example.reddit.api.RedditThreadResponse;
import com.example.reddit.reddit.RedditClient;
import com.example.reddit.reddit.RedditClientException;
import com.example.reddit.reddit.RedditThreadComment;
import com.example.reddit.reddit.RedditThreadPage;
import com.example.reddit.reddit.RedditThreadPost;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedditThreadServiceTest {
    private static final RedditThreadPost POST = new RedditThreadPost(
            "post1", "Daytrading", "Title", "Body", "op", 10, 0.9, "Strategy", 6,
            Instant.parse("2026-12-17T15:00:00Z"), "https://www.reddit.com/r/Daytrading/comments/post1/");

    private RedditClient client;
    private RedditThreadService service;

    @BeforeEach
    void setUp() {
        client = mock(RedditClient.class);
        service = new RedditThreadService(client, new RedditPostReferenceResolver());
    }

    @Test
    void fullModeMergesEverySortOrderIntoOneTree() {
        when(client.fetchThreadPage(eq("post1"), anyString()))
                .thenReturn(new RedditThreadPage(POST, List.of()));
        when(client.fetchThreadPage("post1", "confidence")).thenReturn(new RedditThreadPage(POST, List.of(
                comment("a", null, "reader", 0),
                comment("a1", "a", "op", 2))));
        when(client.fetchThreadPage("post1", "new")).thenReturn(new RedditThreadPage(POST, List.of(
                comment("a", null, "reader", 0),
                comment("a0", "a", "other", 1),
                comment("b", null, "other", 3),
                comment("orphan", "missing", "other", 4))));

        RedditThreadResponse response = service.fetch(new RedditThreadRequest("post1", null, null));

        verify(client, times(6)).fetchThreadPage(eq("post1"), anyString());
        assertEquals(5, response.coverage().commentsReturned());
        assertEquals(6, response.coverage().commentCountReported());
        assertFalse(response.coverage().complete());
        assertEquals(RedditThreadService.FULL_SORTS, response.coverage().sortsFetched());
        assertEquals("op", response.post().author());

        List<RedditThreadCommentResponse> roots = response.comments();
        assertEquals(List.of("a", "b", "orphan"), roots.stream().map(RedditThreadCommentResponse::redditId).toList());
        RedditThreadCommentResponse a = roots.getFirst();
        assertEquals(List.of("a0", "a1"), a.replies().stream().map(RedditThreadCommentResponse::redditId).toList());
        RedditThreadCommentResponse opReply = a.replies().get(1);
        assertTrue(opReply.isOp());
        assertEquals(1, opReply.depth());
        assertFalse(a.isOp());
        assertEquals("missing", roots.get(2).parentRedditId());
        assertEquals(0, roots.get(2).depth());
    }

    @Test
    void quickModeMakesOneCall() {
        when(client.fetchThreadPage("post1", "confidence")).thenReturn(new RedditThreadPage(POST, List.of()));

        RedditThreadResponse response = service.fetch(new RedditThreadRequest(null, "https://redd.it/post1", "quick"));

        verify(client, times(1)).fetchThreadPage(eq("post1"), anyString());
        assertEquals(List.of("confidence"), response.coverage().sortsFetched());
    }

    @Test
    void failedSortsAreReportedWhenOthersSucceed() {
        when(client.fetchThreadPage(eq("post1"), anyString()))
                .thenReturn(new RedditThreadPage(POST, List.of(comment("a", null, "x", 0))));
        when(client.fetchThreadPage("post1", "qa")).thenThrow(new RedditClientException("boom", 500));

        RedditThreadResponse response = service.fetch(new RedditThreadRequest("post1", null, "full"));

        assertEquals(List.of("qa"), response.coverage().sortsFailed());
        assertEquals(1, response.coverage().commentsReturned());
    }

    @Test
    void missingPostIsNotFoundWithoutFurtherCalls() {
        when(client.fetchThreadPage("post1", "confidence")).thenThrow(new RedditClientException("gone", 404));

        ThreadRequestException error = assertThrows(ThreadRequestException.class,
                () -> service.fetch(new RedditThreadRequest("post1", null, "full")));

        assertEquals(404, error.getResponse().getStatus());
        verify(client, never()).fetchThreadPage("post1", "top");
    }

    @Test
    void providerFailureOnEverySortIsBadGateway() {
        when(client.fetchThreadPage(eq("post1"), anyString())).thenThrow(new RedditClientException("down", 503));

        ThreadRequestException error = assertThrows(ThreadRequestException.class,
                () -> service.fetch(new RedditThreadRequest("post1", null, "full")));

        assertEquals(502, error.getResponse().getStatus());
    }

    @Test
    void usedUpCreditsStopFurtherCallsAndExplainWhy() {
        when(client.fetchThreadPage("post1", "confidence"))
                .thenThrow(new RedditClientException("credits are used up, resets tomorrow", 402));

        ThreadRequestException error = assertThrows(ThreadRequestException.class,
                () -> service.fetch(new RedditThreadRequest("post1", null, "full")));

        assertEquals(502, error.getResponse().getStatus());
        assertTrue(error.getMessage().contains("resets tomorrow"));
        verify(client, times(1)).fetchThreadPage(eq("post1"), anyString());
    }

    @Test
    void rejectedKeyPartWayKeepsCommentsAndReportsRemainingSortsAsFailed() {
        when(client.fetchThreadPage("post1", "confidence"))
                .thenReturn(new RedditThreadPage(POST, List.of(comment("a", null, "x", 0))));
        when(client.fetchThreadPage("post1", "top")).thenThrow(new RedditClientException("rejected", 401));

        RedditThreadResponse response = service.fetch(new RedditThreadRequest("post1", null, "full"));

        assertEquals(List.of("confidence"), response.coverage().sortsFetched());
        assertEquals(List.of("top", "new", "old", "qa", "controversial"), response.coverage().sortsFailed());
        assertEquals(1, response.coverage().commentsReturned());
        verify(client, times(2)).fetchThreadPage(eq("post1"), anyString());
    }

    @Test
    void mutualParentsDoNotDropComments() {
        RedditThreadResponse response = RedditThreadService.toResponse(POST, new java.util.LinkedHashMap<>(java.util.Map.of(
                "x", comment("x", "y", "u", 0),
                "y", comment("y", "x", "u", 1))), List.of("confidence"), List.of());

        assertEquals(2, response.coverage().commentsReturned());
        assertEquals(2, countNodes(response.comments()));
    }

    private static int countNodes(List<RedditThreadCommentResponse> nodes) {
        return nodes.stream().mapToInt(node -> 1 + countNodes(node.replies())).sum();
    }

    private static RedditThreadComment comment(String id, String parent, String author, int minute) {
        return new RedditThreadComment(id, parent, author, "body " + id, 1,
                Instant.parse("2026-12-17T16:00:00Z").plusSeconds(60L * minute), false);
    }
}
