package org.anarchyhub.connect.core.model;

import java.util.List;

/**
 * Where a clan application sits in review.
 *
 * <p>The transitions listed here mirror the dashboard's state machine so the GUI can offer
 * plausible next steps rather than all six statuses at once. They are a filter on what to
 * draw, never a decision: the API is the only authority on whether a move is legal, and a
 * refused move comes back as 409 with the reason, which is surfaced as-is.
 */
public enum ApplicationStatus {
    PENDING("Pending"),
    REVIEWING("Reviewing"),
    INTERVIEW("Interview"),
    TRIAL("Trial"),
    APPROVED("Approved"),
    REJECTED("Rejected"),
    /** A status this build does not know. Offers no transitions. */
    UNKNOWN("Unknown");

    private final String label;

    ApplicationStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean terminal() {
        return this == APPROVED || this == REJECTED;
    }

    /** Statuses the dashboard would normally offer from here. */
    public List<ApplicationStatus> likelyTransitions() {
        return switch (this) {
            case PENDING -> List.of(REVIEWING, REJECTED);
            case REVIEWING -> List.of(INTERVIEW, TRIAL, APPROVED, REJECTED);
            case INTERVIEW -> List.of(TRIAL, APPROVED, REJECTED);
            case TRIAL -> List.of(APPROVED, REJECTED);
            case APPROVED, REJECTED, UNKNOWN -> List.of();
        };
    }

    public static ApplicationStatus parse(String raw) {
        if (raw == null) {
            return UNKNOWN;
        }
        for (ApplicationStatus status : values()) {
            if (status.name().equalsIgnoreCase(raw.trim())) {
                return status;
            }
        }
        return UNKNOWN;
    }
}
