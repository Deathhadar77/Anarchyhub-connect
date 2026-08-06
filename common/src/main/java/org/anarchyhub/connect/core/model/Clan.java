package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

/**
 * A clan's public face.
 *
 * <p>The directory, the clan-token endpoint and the {@code activeTagClan} of a profile all
 * return subsets of this shape, so fields absent from a given endpoint stay null or -1
 * rather than being invented. {@code level} and {@code memberCount} in particular only come
 * back from {@code GET /clan} and the directory.
 */
public record Clan(
        String id,
        String tag,
        String name,
        String slug,
        int level,
        int memberCount
) {

    /** The bracketed tag as it appears beside a player's name, or empty when there is none. */
    public String bracketedTag() {
        return tag == null || tag.isBlank() ? "" : "[" + tag + "]";
    }

    public String displayName() {
        if (name != null && !name.isBlank()) {
            return name;
        }
        return tag == null || tag.isBlank() ? "Unknown clan" : tag;
    }

    public boolean hasMemberCount() {
        return memberCount >= 0;
    }

    public boolean hasLevel() {
        return level >= 0;
    }

    public static Clan from(JsonObject source) {
        if (source == null) {
            return null;
        }
        return new Clan(
                Json.string(source, "id"),
                Json.string(source, "tag"),
                Json.string(source, "name"),
                Json.string(source, "slug"),
                Json.integer(source, "level", -1),
                Json.integer(source, "memberCount", -1)
        );
    }

    /** Reads the {@code { "clan": { ... } }} wrapper the clan endpoints return. */
    public static Clan fromEnvelope(JsonObject data) {
        return from(Json.object(data, "clan"));
    }
}
