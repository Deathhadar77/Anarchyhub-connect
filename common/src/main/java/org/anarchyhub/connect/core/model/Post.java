package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import java.time.Instant;

/**
 * A post, as returned by the feed, a player's own posts, a tag listing or a post by id.
 *
 * <p>The lighter list endpoints omit the author and the counts, so those stay null and -1
 * respectively instead of being defaulted — a post rendered with "0 comments" when the
 * endpoint simply did not say is worse than one rendered with nothing.
 */
public record Post(
        String id,
        String shortId,
        String content,
        String imageUrl,
        User author,
        Instant createdAt,
        int reactionCount,
        int commentCount,
        String url
) {

    public boolean hasImage() {
        return imageUrl != null && !imageUrl.isBlank();
    }

    public boolean hasCounts() {
        return reactionCount >= 0 || commentCount >= 0;
    }

    /**
     * The canonical link, which includes the slug built from the post's text.
     *
     * <p>Prefer the url the API returned over one assembled from the id: bare ids redirect to
     * the canonical form, and a link that takes a redirect reads as second hand wherever it
     * is posted.
     */
    public String webUrl(String siteBase) {
        if (url != null && !url.isBlank()) {
            return url;
        }
        return siteBase + "/posts/" + (id == null ? "" : id);
    }

    public static Post from(JsonObject source) {
        if (source == null) {
            return null;
        }
        JsonObject author = Json.object(source, "author");
        return new Post(
                Json.string(source, "id"),
                Json.string(source, "shortId"),
                Json.string(source, "content", ""),
                Json.string(source, "imageUrl"),
                author == null ? null : User.from(author),
                Json.instant(source, "createdAt"),
                Json.integer(source, "reactionCount", -1),
                Json.integer(source, "commentCount", -1),
                Json.string(source, "url")
        );
    }

    public static Post fromEnvelope(JsonObject data) {
        Post post = from(Json.object(data, "post"));
        // A created post carries its canonical url beside the post rather than inside it.
        String url = Json.string(data, "url");
        if (post != null && url != null && (post.url() == null || post.url().isBlank())) {
            return new Post(post.id(), post.shortId(), post.content(), post.imageUrl(),
                    post.author(), post.createdAt(), post.reactionCount(), post.commentCount(),
                    url);
        }
        return post;
    }
}
