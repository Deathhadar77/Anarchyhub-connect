package org.anarchyhub.connect;

import org.anarchyhub.connect.core.api.AnarchyHubClient;
import org.anarchyhub.connect.core.auth.Credential;

import java.util.Optional;

/**
 * Everything {@code /post} does, with no Minecraft and no Fabric in it.
 *
 * <p>The two entrypoints register the command and turn a string into a chat line, because the
 * command API and the chat types are the one part that differs between Minecraft versions.
 * Everything worth getting right — what counts as empty, which token is needed, what to say
 * when the write is refused — is here, once.
 *
 * <p>The command is client side. Typing it never sends a chat packet, so the words go to
 * AnarchyHub over HTTPS and nowhere near whatever Minecraft server is being played on. That is
 * the same promise the rest of the mod makes, and it is the reason to type {@code /post}
 * rather than paste a post into a chat box.
 */
public final class PostCommand {

    /** Marks the mod's own chat lines, so it is obvious what put them there. */
    private static final String PREFIX = "[AnarchyHub] ";

    /**
     * How this class answers, without knowing what chat is.
     *
     * <p>Implementations are called from a network thread. Minecraft's chat may only be
     * touched from the client thread, so a host has to hand the message across rather than
     * write it where it stands.
     */
    @FunctionalInterface
    public interface Reply {
        void say(String message, boolean error);
    }

    private PostCommand() {
    }

    /** Posts {@code content} to the token holder's timeline, reporting progress as it goes. */
    public static void run(String content, Reply reply) {
        // What was typed is judged before the mod's own state, so the answer names the thing
        // the person can actually do something about.
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            reply.say(PREFIX + "Nothing to post.", true);
            return;
        }
        // Checked here as well as in the client, so the length is named while the words are
        // still in the chat box and can be shortened rather than retyped.
        if (text.length() > AnarchyHubClient.MAX_POST_LENGTH) {
            reply.say(PREFIX + "That is " + text.length() + " characters, and the limit is "
                    + AnarchyHubClient.MAX_POST_LENGTH + ".", true);
            return;
        }

        ModSession session = ModSession.get();
        if (session == null) {
            reply.say(PREFIX + "The mod has not finished starting up.", true);
            return;
        }

        Optional<Credential> personal = session.personal();
        if (personal.isEmpty()) {
            reply.say(PREFIX + "No personal token set up yet. Press H to add one.", true);
            return;
        }

        reply.say(PREFIX + "Posting...", false);
        session.client().createPost(personal.get(), text, null)
                .thenAccept(result -> {
                    if (!result.ok()) {
                        reply.say(PREFIX + result.errorMessage(), true);
                        return;
                    }
                    String url = result.value()
                            .map(post -> post.webUrl(ModSession.SITE_URL))
                            .orElse(null);
                    reply.say(PREFIX + "Posted." + (url == null ? "" : " " + url), false);
                })
                .exceptionally(thrown -> {
                    reply.say(PREFIX + "Could not reach AnarchyHub.", true);
                    return null;
                });
    }

    /** Shown when {@code /post} is typed with nothing after it. */
    public static String usage() {
        return PREFIX + "Usage: /post <what you want to say>";
    }
}
