package org.anarchyhub.connect.core.model;

import org.anarchyhub.connect.core.auth.Scope;

import java.util.Set;

/**
 * A member's rank within a clan, and the ceiling on what a clan token they mint may carry.
 *
 * <p>The API applies this cap twice: once when the token is created, and again on every
 * request against the holder's current rank. This mod mirrors it only to decide what to
 * draw — a demotion takes effect server-side on the next request whatever the GUI believes,
 * so nothing here is treated as permission, only as a hint about what to show.
 */
public enum ClanRank {
    OWNER("Owner", 6),
    OFFICER("Officer", 5),
    RECRUITER("Recruiter", 4),
    MEMBER("Member", 3),
    TRIAL("Trial", 2),
    ALLY("Ally", 1),
    /** A rank this build does not know. Treated as the least privileged. */
    UNKNOWN("Unknown", 0);

    private final String label;
    private final int precedence;

    ClanRank(String label, int precedence) {
        this.label = label;
        this.precedence = precedence;
    }

    public String label() {
        return label;
    }

    /** Higher sorts first in the roster. */
    public int precedence() {
        return precedence;
    }

    /** Whether this rank reviews applications, and so may hold the application scopes. */
    public boolean reviewsApplications() {
        return this == OWNER || this == OFFICER || this == RECRUITER;
    }

    /**
     * The clan scopes a token minted by this rank may carry.
     *
     * <p>Allies are the deliberate outlier: they are members of another clan holding a
     * courtesy rank, so they get the clan's public face and nothing about its people.
     */
    public Set<Scope> grantableScopes() {
        if (reviewsApplications()) {
            return Set.of(Scope.CLAN_READ, Scope.ROSTER_READ, Scope.APPLICATIONS_READ,
                    Scope.APPLICATIONS_WRITE, Scope.EVENTS_READ, Scope.VOUCHES_READ);
        }
        if (this == MEMBER || this == TRIAL) {
            return Set.of(Scope.CLAN_READ, Scope.ROSTER_READ, Scope.EVENTS_READ, Scope.VOUCHES_READ);
        }
        if (this == ALLY) {
            return Set.of(Scope.CLAN_READ, Scope.EVENTS_READ);
        }
        return Set.of();
    }

    public static ClanRank parse(String raw) {
        if (raw == null) {
            return UNKNOWN;
        }
        for (ClanRank rank : values()) {
            if (rank.name().equalsIgnoreCase(raw.trim())) {
                return rank;
            }
        }
        return UNKNOWN;
    }
}
