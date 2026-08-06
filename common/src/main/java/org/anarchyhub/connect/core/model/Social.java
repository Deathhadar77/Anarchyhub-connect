package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import java.time.Instant;

/** Comments, notifications and connections: the small shapes that hang off a profile. */
public final class Social {

    private Social() {
    }

    /**
     * A comment, whether it sits under a post or answers another comment.
     *
     * <p>Those are one shape with one optional argument, which is how AnarchyHub models the
     * act: {@code parentId} is the comment being answered, and {@code rootId} is the top of
     * the chain it hangs from. The site only ever draws two levels, but both ids travel on
     * every row, so who answered whom survives the flattening.
     *
     * <p>List endpoints send a lighter row than a freshly written comment does, so the counts
     * stay -1 rather than 0 where the endpoint simply did not say — the same rule {@link Post}
     * follows, and for the same reason.
     */
    public record Comment(String id, String postId, String parentId, String rootId,
                          String content, String imageUrl, User author, Instant createdAt,
                          Instant editedAt, boolean deleted, int reactionCount, int replyCount,
                          String url) {

        /** True when this answers another comment rather than the post itself. */
        public boolean isReply() {
            return parentId != null && !parentId.isBlank();
        }

        /**
         * True when there is a chain worth fetching under this comment.
         *
         * <p>This is a guard rather than a display hint. Only a top level comment has a chain,
         * and asking the API for the replies to a reply answers 400 rather than an empty list,
         * so this is the condition to check before calling for them.
         */
        public boolean hasReplies() {
            return !isReply() && replyCount > 0;
        }

        public boolean hasImage() {
            return imageUrl != null && !imageUrl.isBlank();
        }

        public static Comment from(JsonObject source) {
            if (source == null) {
                return null;
            }
            JsonObject author = Json.object(source, "author");
            return new Comment(
                    Json.string(source, "id"),
                    Json.string(source, "postId"),
                    Json.string(source, "parentId"),
                    Json.string(source, "rootId"),
                    Json.string(source, "content", ""),
                    Json.string(source, "imageUrl"),
                    author == null ? null : User.from(author),
                    Json.instant(source, "createdAt"),
                    Json.instant(source, "editedAt"),
                    Json.bool(source, "deleted", false),
                    Json.integer(source, "reactionCount", -1),
                    Json.integer(source, "replyCount", -1),
                    null
            );
        }

        /**
         * Reads the wrapper a written comment comes back in.
         *
         * <p>The url beside it addresses the whole chain rather than this row — answering a
         * comment returns the link to the comment answered — so it is kept as given rather
         * than assembled from this comment's own id.
         */
        public static Comment fromEnvelope(JsonObject data) {
            Comment comment = from(Json.object(data, "comment"));
            String url = Json.string(data, "url");
            if (comment == null || url == null || url.isBlank()) {
                return comment;
            }
            return new Comment(comment.id(), comment.postId(), comment.parentId(),
                    comment.rootId(), comment.content(), comment.imageUrl(), comment.author(),
                    comment.createdAt(), comment.editedAt(), comment.deleted(),
                    comment.reactionCount(), comment.replyCount(), url);
        }
    }

    /**
     * One notification.
     *
     * <p>{@code href} is a site-relative path such as {@code /posts/clp01}. It is turned into
     * a full URL only at the point the player asks to open it, so a malformed or unexpected
     * href never becomes a link this mod silently follows.
     */
    public record Notification(String id, String type, boolean read, String href,
                               String postId, Instant createdAt) {

        /** Human wording for the notification type, since the API sends a raw enum name. */
        public String describe() {
            if (type == null || type.isBlank()) {
                return "Notification";
            }
            return switch (type) {
                case "COMMENT" -> "New comment";
                case "REACTION" -> "New reaction";
                case "VOUCH" -> "New vouch";
                case "APPLICATION" -> "Application update";
                case "CLAN_EVENT" -> "Clan event";
                case "CONNECTION" -> "New connection";
                case "MENTION" -> "You were mentioned";
                // Unknown types are shown tidied rather than hidden: a notification the mod
                // does not recognise is still one the player is entitled to see.
                default -> tidy(type);
            };
        }

        private static String tidy(String raw) {
            String spaced = raw.replace('_', ' ').toLowerCase();
            return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
        }

        public boolean hasLink() {
            return href != null && href.startsWith("/");
        }

        public static Notification from(JsonObject source) {
            if (source == null) {
                return null;
            }
            // payload.postId is the real row id. The href is a display link built from the
            // post's slug and shortId, so feeding it to GET /posts/{id} answers Not found.
            JsonObject payload = Json.object(source, "payload");
            String postId = Json.string(payload, "postId");
            return new Notification(
                    Json.string(source, "id"),
                    Json.string(source, "type"),
                    Json.bool(source, "read", false),
                    Json.string(source, "href"),
                    postId,
                    Json.instant(source, "createdAt")
            );
        }
    }

    /**
     * Somebody this account follows.
     *
     * <p>Connections are one directional on AnarchyHub: this is who the token holder
     * follows, not who follows them, and there is no pending state.
     */
    public record Connection(String id, Instant since, User user) {
        public static Connection from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new Connection(
                    Json.string(source, "id"),
                    Json.instant(source, "since"),
                    User.from(Json.object(source, "user"))
            );
        }
    }
}
