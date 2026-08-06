package org.anarchyhub.connect.core.json;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Safe accessors over Gson, which Minecraft ships on every version this mod targets.
 *
 * <p>AnarchyHub omits fields rather than sending them null in some places and sends an
 * explicit null in others — {@code discordId} and {@code activeTagClan} both do this. Every
 * reader here treats absent and null identically and returns a fallback, so a shape change
 * on the server degrades one field instead of failing the whole screen.
 *
 * <p>Reflection-based binding is deliberately not used: it would tie field names to obfuscated
 * class layouts and behave differently under Minecraft's remapping on the 1.21.x targets.
 */
public final class Json {

    private Json() {
    }

    public static JsonObject parseObject(String raw) throws JsonShapeException {
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                throw new JsonShapeException("Expected a JSON object at the top level");
            }
            return parsed.getAsJsonObject();
        } catch (JsonShapeException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new JsonShapeException("Response was not valid JSON");
        }
    }

    public static JsonObject object(JsonObject source, String field) {
        if (source == null) {
            return null;
        }
        JsonElement value = source.get(field);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    public static String string(JsonObject source, String field, String fallback) {
        JsonElement value = source == null ? null : source.get(field);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return fallback;
        }
        return value.getAsString();
    }

    public static String string(JsonObject source, String field) {
        return string(source, field, null);
    }

    public static int integer(JsonObject source, String field, int fallback) {
        JsonElement value = source == null ? null : source.get(field);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean bool(JsonObject source, String field, boolean fallback) {
        JsonElement value = source == null ? null : source.get(field);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * Reads an ISO-8601 timestamp. Returns null when absent or unparseable, which callers
     * render as a dash rather than as the epoch — a missing date and 1970 look identical
     * to a formatter but mean very different things to somebody reading a roster.
     */
    public static Instant instant(JsonObject source, String field) {
        String raw = string(source, field);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public static List<String> strings(JsonObject source, String field) {
        List<String> out = new ArrayList<>();
        JsonElement value = source == null ? null : source.get(field);
        if (value == null || !value.isJsonArray()) {
            return out;
        }
        for (JsonElement entry : value.getAsJsonArray()) {
            if (entry != null && entry.isJsonPrimitive()) {
                out.add(entry.getAsString());
            }
        }
        return out;
    }

    /**
     * Maps a JSON array of objects. Entries that are not objects are skipped rather than
     * failing the page, so one malformed row cannot empty a roster.
     */
    public static <T> List<T> mapArray(JsonObject source, String field, Function<JsonObject, T> mapper) {
        List<T> out = new ArrayList<>();
        JsonElement value = source == null ? null : source.get(field);
        if (value == null || !value.isJsonArray()) {
            return out;
        }
        JsonArray array = value.getAsJsonArray();
        for (JsonElement entry : array) {
            if (entry == null || !entry.isJsonObject()) {
                continue;
            }
            T mapped = mapper.apply(entry.getAsJsonObject());
            if (mapped != null) {
                out.add(mapped);
            }
        }
        return out;
    }

    /** Thrown when a response is not JSON, or not the shape the endpoint documents. */
    public static final class JsonShapeException extends Exception {
        public JsonShapeException(String message) {
            super(message);
        }
    }
}
