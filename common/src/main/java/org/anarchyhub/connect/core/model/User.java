package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import java.util.List;

/**
 * A player's public profile.
 *
 * <p>{@code GET /me} and {@code GET /users/{handle}} return a byte-identical shape, so one
 * record reads both. Email is never included by any endpoint and so has no field here.
 *
 * <p>{@code mcUsername} is only populated once the UUID challenge has passed. An unverified
 * claim comes back absent rather than as text, which is why the GUI must check
 * {@link #verified()} before presenting a Minecraft name as fact.
 */
public record User(
        String id,
        String handle,
        String username,
        String discordId,
        String mcUsername,
        String minecraftUuid,
        boolean verified,
        String avatarUrl,
        String bio,
        List<String> skills,
        Clan activeTagClan
) {

    public User {
        skills = skills == null ? List.of() : List.copyOf(skills);
    }

    /** What to show as the primary name. Falls back through username, handle, then id. */
    public String displayName() {
        if (username != null && !username.isBlank()) {
            return username;
        }
        if (handle != null && !handle.isBlank()) {
            return handle;
        }
        return id == null ? "Unknown" : id;
    }

    /** The handle with its leading marker, for display next to the display name. */
    public String atHandle() {
        return handle == null || handle.isBlank() ? "" : "@" + handle;
    }

    /** True only when there is a Minecraft name the server has actually confirmed. */
    public boolean hasVerifiedMinecraftName() {
        return verified && mcUsername != null && !mcUsername.isBlank();
    }

    public static User from(JsonObject source) {
        if (source == null) {
            return null;
        }
        JsonObject tagClan = Json.object(source, "activeTagClan");
        return new User(
                Json.string(source, "id"),
                Json.string(source, "handle"),
                Json.string(source, "username"),
                Json.string(source, "discordId"),
                Json.string(source, "mcUsername"),
                Json.string(source, "minecraftUuid"),
                Json.bool(source, "verified", false),
                Json.string(source, "avatarUrl"),
                Json.string(source, "bio"),
                Json.strings(source, "skills"),
                tagClan == null ? null : Clan.from(tagClan)
        );
    }

    /** Reads the {@code { "user": { ... } }} wrapper both profile endpoints return. */
    public static User fromEnvelope(JsonObject data) {
        return from(Json.object(data, "user"));
    }
}
