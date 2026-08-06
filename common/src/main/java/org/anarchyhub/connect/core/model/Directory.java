package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import java.util.List;

/** Reputation, servers, the leaderboard and search: the public directory shapes. */
public final class Directory {

    private Directory() {
    }

    /**
     * A reputation score and the vouches it was computed from.
     *
     * <p>{@code flagged} is only ever returned about yourself — how many of a player's
     * vouches moderation is holding is told to that player and to nobody else. It is -1 on
     * anybody else's reputation, which is how the GUI knows not to draw the row at all.
     */
    public record Reputation(int score, int vouches, int flagged) {

        public boolean knowsFlagged() {
            return flagged >= 0;
        }

        public static Reputation from(JsonObject data) {
            if (data == null) {
                return new Reputation(0, 0, -1);
            }
            return new Reputation(
                    Json.integer(data, "score", 0),
                    Json.integer(data, "vouches", 0),
                    Json.integer(data, "flagged", -1)
            );
        }
    }

    /** A server players organise around. */
    public record ServerEntry(String id, String name, String domain) {
        public static ServerEntry from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new ServerEntry(
                    Json.string(source, "id"),
                    Json.string(source, "name", "Unnamed server"),
                    Json.string(source, "domain", "")
            );
        }
    }

    /** One row of the reputation leaderboard. */
    public record LeaderboardEntry(int rank, int score, User user) {
        public static LeaderboardEntry from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new LeaderboardEntry(
                    Json.integer(source, "rank", 0),
                    Json.integer(source, "score", 0),
                    User.from(Json.object(source, "user"))
            );
        }
    }

    /**
     * Search results.
     *
     * <p>Search is the one list endpoint that does not return {@code items}/{@code nextCursor}
     * but two named arrays, so it does not go through {@link Page}.
     */
    public record SearchResults(List<User> players, List<Clan> clans) {

        public SearchResults {
            players = players == null ? List.of() : List.copyOf(players);
            clans = clans == null ? List.of() : List.copyOf(clans);
        }

        public boolean isEmpty() {
            return players.isEmpty() && clans.isEmpty();
        }

        public int total() {
            return players.size() + clans.size();
        }

        public static SearchResults from(JsonObject data) {
            if (data == null) {
                return new SearchResults(List.of(), List.of());
            }
            return new SearchResults(
                    Json.mapArray(data, "players", User::from),
                    Json.mapArray(data, "clans", Clan::from)
            );
        }
    }
}
