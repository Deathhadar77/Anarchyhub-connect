package org.anarchyhub.connect.core.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.auth.TokenKind;
import org.anarchyhub.connect.core.http.ApiResult;
import org.anarchyhub.connect.core.http.ApiTransport;
import org.anarchyhub.connect.core.model.Social;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommentsTest {

    private static JsonObject json(String raw) {
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    // ---- the model -------------------------------------------------------------

    @Test
    void readsTheIdsThatSayWhoAnsweredWhom() {
        Social.Comment comment = Social.Comment.from(json("""
                {"id":"clc9x2","postId":"clp01","parentId":"clc1","rootId":"clc1",
                 "content":"Nine, same as last week.","replyCount":0,"reactionCount":2}
                """));

        assertEquals("clc9x2", comment.id());
        assertEquals("clc1", comment.parentId());
        assertEquals("clc1", comment.rootId());
        assertTrue(comment.isReply());
    }

    @Test
    void aTopLevelCommentIsNotAReply() {
        Social.Comment comment = Social.Comment.from(json("""
                {"id":"clc1","postId":"clp01","content":"What time?","replyCount":3}
                """));

        assertFalse(comment.isReply());
        assertTrue(comment.hasReplies());
    }

    @Test
    void neverOffersToFetchTheRepliesOfAReply() {
        // The API answers 400 for this, not an empty list, so the guard has to hold even when
        // the row claims a reply count.
        Social.Comment reply = Social.Comment.from(json("""
                {"id":"clc9x2","parentId":"clc1","rootId":"clc1","replyCount":4}
                """));

        assertTrue(reply.isReply());
        assertFalse(reply.hasReplies(), "a reply has no chain of its own to ask for");
    }

    @Test
    void leavesCountsUnknownRatherThanZeroWhenTheEndpointDidNotSay() {
        Social.Comment light = Social.Comment.from(json("""
                {"id":"clc1","content":"What time?"}
                """));

        assertEquals(-1, light.replyCount());
        assertEquals(-1, light.reactionCount());
        assertFalse(light.hasReplies(), "unknown is not the same as having replies");
    }

    @Test
    void takesTheThreadLinkFromBesideTheCommentRatherThanInsideIt() {
        Social.Comment written = Social.Comment.fromEnvelope(json("""
                {"comment":{"id":"clc9x2","parentId":"clc1","rootId":"clc1","content":"Nine."},
                 "url":"https://anarchyhub.org/comments/clc1"}
                """));

        assertEquals("https://anarchyhub.org/comments/clc1", written.url());
    }

    @Test
    void aListedCommentHasNoLinkOfItsOwn() {
        assertNull(Social.Comment.from(json("{\"id\":\"clc1\"}")).url());
    }

    // ---- what the client refuses before spending a request ---------------------

    /**
     * The message this client refuses a comment with, or null when it let it through.
     *
     * <p>The base URL has to be https — the transport refuses anything else, on the grounds
     * that a bearer token sent in clear is a token given away — so this points at a port with
     * nothing behind it. Anything refused locally never gets that far, which is the behaviour
     * under test; anything not refused fails to connect, and that is read as "let through".
     */
    private static String refusalFor(String content, String postId) {
        try (ApiTransport transport = new ApiTransport("https://localhost:1")) {
            AnarchyHubClient client = new AnarchyHubClient(transport);
            Credential credential =
                    Credential.ofStored("ahub_abcdef123456_secret", TokenKind.PERSONAL);
            try {
                ApiResult<Social.Comment> result =
                        client.createComment(credential, postId, content, null).join();
                return result.ok() ? null : result.errorMessage();
            } catch (CompletionException unreachable) {
                return null;
            }
        }
    }

    @Test
    void refusesAnOverlongCommentWithoutAskingTheServer() {
        String refusal = refusalFor("x".repeat(AnarchyHubClient.MAX_COMMENT_LENGTH + 1), "clp01");

        assertNotNull(refusal, "an overlong comment must not reach the network");
        assertTrue(refusal.contains(String.valueOf(AnarchyHubClient.MAX_COMMENT_LENGTH)), refusal);
    }

    @Test
    void acceptsACommentExactlyAtTheCeiling() {
        // The boundary belongs to the server. An off-by-one here would refuse a legal comment
        // locally, and the server would never get the chance to disagree.
        String refusal = refusalFor("x".repeat(AnarchyHubClient.MAX_COMMENT_LENGTH), "clp01");

        assertFalse(refusal != null && refusal.contains("at most"),
                "a comment of exactly the maximum length must not be refused here");
    }

    @Test
    void refusesAnEmptyComment() {
        assertNotNull(refusalFor("   ", "clp01"));
    }

    @Test
    void refusesACommentWithNoPostToGoUnder() {
        String refusal = refusalFor("Nine.", "");

        assertNotNull(refusal);
        assertTrue(refusal.contains("post"), refusal);
    }
}
