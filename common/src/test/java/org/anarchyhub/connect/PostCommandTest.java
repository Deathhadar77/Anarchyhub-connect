package org.anarchyhub.connect;

import org.anarchyhub.connect.core.api.AnarchyHubClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What {@code /post} says back, with no session started.
 *
 * <p>That is the point rather than a limitation: none of these reach the network, and a
 * command that answered a typing mistake with a crash in chat would be worse than one that
 * never posted at all.
 */
class PostCommandTest {

    private record Said(String message, boolean error) {
    }

    private final List<Said> said = new ArrayList<>();
    private final PostCommand.Reply reply = (message, error) -> said.add(new Said(message, error));

    private Said only() {
        assertEquals(1, said.size(), "expected exactly one answer, got " + said);
        return said.get(0);
    }

    @Test
    void refusesAnEmptyPost() {
        PostCommand.run("", reply);

        assertTrue(only().error());
        assertTrue(only().message().contains("Nothing to post"), only().message());
    }

    @Test
    void treatsSpacesAsNothing() {
        PostCommand.run("     ", reply);

        assertTrue(only().error());
    }

    @Test
    void survivesNothingAtAllRatherThanThrowingIntoChat() {
        PostCommand.run(null, reply);

        assertTrue(only().error());
    }

    @Test
    void namesTheLengthAndTheLimitWhenAPostIsTooLong() {
        int tooLong = AnarchyHubClient.MAX_POST_LENGTH + 40;
        PostCommand.run("x".repeat(tooLong), reply);

        Said answer = only();
        assertTrue(answer.error());
        assertTrue(answer.message().contains(String.valueOf(tooLong)), answer.message());
        assertTrue(answer.message().contains(String.valueOf(AnarchyHubClient.MAX_POST_LENGTH)),
                answer.message());
    }

    @Test
    void saysSoWhenTheModIsNotRunningInsteadOfPosting() {
        // No ModSession exists in a test, which stands in for being called before startup
        // finished. It has to answer, and it must not reach the network to do it.
        PostCommand.run("Base tour tonight.", reply);

        Said answer = only();
        assertTrue(answer.error());
        assertFalse(answer.message().contains("Posted"), answer.message());
    }

    @Test
    void everyAnswerIsMarkedAsComingFromTheMod() {
        PostCommand.run("", reply);

        assertTrue(only().message().startsWith("[AnarchyHub]"), only().message());
        assertTrue(PostCommand.usage().startsWith("[AnarchyHub]"), PostCommand.usage());
    }
}
