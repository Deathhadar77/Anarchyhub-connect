package org.anarchyhub.connect.core.model;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.json.Json;

import java.time.Duration;
import java.time.Instant;

/** Rosters, applications, events and vouches: the rows a clan is made of. */
public final class ClanData {

    private ClanData() {
    }

    /**
     * One person's place in a clan. Returned both by {@code /clan/members} (with the user)
     * and by {@code /me/clans} (with the clan), so both sides are nullable.
     */
    public record Membership(ClanRank role, Instant joinedAt, User user, Clan clan) {
        public static Membership from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new Membership(
                    ClanRank.parse(Json.string(source, "role")),
                    Json.instant(source, "joinedAt"),
                    User.from(Json.object(source, "user")),
                    Clan.from(Json.object(source, "clan"))
            );
        }
    }

    /**
     * An application to join a clan.
     *
     * <p>Reviewer notes are never returned by any endpoint, so there is no field for them.
     * The applicant is present on the clan-side listing and the clan on the applicant-side
     * listing, never both.
     */
    public record Application(String id, ApplicationStatus status, User applicant, Clan clan,
                              Instant createdAt) {
        public static Application from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new Application(
                    Json.string(source, "id"),
                    ApplicationStatus.parse(Json.string(source, "status")),
                    User.from(Json.object(source, "applicant")),
                    Clan.from(Json.object(source, "clan")),
                    Json.instant(source, "createdAt")
            );
        }

        public static Application fromEnvelope(JsonObject data) {
            return from(Json.object(data, "application"));
        }
    }

    /** A scheduled clan event. */
    public record Event(String id, String title, Instant startsAt) {

        public boolean upcoming() {
            return startsAt != null && startsAt.isAfter(Instant.now());
        }

        /** Time until this event starts, or zero once it has. */
        public Duration timeUntil() {
            if (startsAt == null) {
                return Duration.ZERO;
            }
            Duration until = Duration.between(Instant.now(), startsAt);
            return until.isNegative() ? Duration.ZERO : until;
        }

        public static Event from(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new Event(
                    Json.string(source, "id"),
                    Json.string(source, "title", "Untitled event"),
                    Json.instant(source, "startsAt")
            );
        }
    }

    /**
     * A vouch one player wrote about another.
     *
     * <p>Flagged vouches are withheld by every endpoint. The list about yourself also
     * includes unverified ones, which the public list about somebody else does not, so the
     * same player can legitimately see two different counts.
     */
    public record Vouch(String id, String text, User from, User to) {
        public static Vouch fromJson(JsonObject source) {
            if (source == null) {
                return null;
            }
            return new Vouch(
                    Json.string(source, "id"),
                    Json.string(source, "text", ""),
                    User.from(Json.object(source, "from")),
                    User.from(Json.object(source, "to"))
            );
        }
    }
}
