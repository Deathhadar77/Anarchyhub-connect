package org.anarchyhub.connect.core.auth;

/**
 * Whether a credential speaks for a person or for one clan.
 *
 * <p>Presenting the wrong kind to an endpoint is a 403 naming a missing scope rather than a
 * 401: the token is perfectly valid, it just does not speak for the subject being asked
 * about. The mod therefore checks the kind before dispatching, so an obvious mismatch never
 * costs a request against the quota.
 */
public enum TokenKind {
    PERSONAL("Personal"),
    CLAN("Clan");

    private final String label;

    TokenKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The endpoint used to prove a token of this kind works and to name who holds it. */
    public String verificationPath() {
        return this == PERSONAL ? "/me" : "/clan";
    }
}
