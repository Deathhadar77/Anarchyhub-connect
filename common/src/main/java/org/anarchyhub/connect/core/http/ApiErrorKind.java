package org.anarchyhub.connect.core.http;

/**
 * Classification of a failed call, derived from the HTTP status rather than the message.
 *
 * <p>AnarchyHub's error strings are written for a human holding the token and are free to
 * change wording; the status is the contract. Every branch in this mod switches on this
 * enum, and the server's sentence is only ever shown or logged verbatim.
 */
public enum ApiErrorKind {
    /** 400 — body was not JSON, or a field was refused. Message names the field. */
    BAD_REQUEST,
    /** 401 — no usable credential: missing, invalid, revoked, expired, or a clan token whose holder has left. */
    UNAUTHENTICATED,
    /** 403 — credential is real but lacks the scope, or the account is banned. */
    FORBIDDEN,
    /** 404 — no such row, or one this credential may not see. */
    NOT_FOUND,
    /** 409 — the write conflicts with the state the row is already in. */
    CONFLICT,
    /** 413 — body over 128 kB. */
    TOO_LARGE,
    /** 415 — a write arrived without a JSON content type. Always a bug in this mod. */
    UNSUPPORTED_MEDIA_TYPE,
    /** 429 — over the per-minute ceiling, or too many failed authentications from this address. */
    RATE_LIMITED,
    /** 5xx — AnarchyHub itself is unwell. Worth retrying later. */
    SERVER_ERROR,
    /** No HTTP response at all: DNS, TLS, timeout, offline. */
    NETWORK,
    /** A response arrived but did not parse, or did not carry the documented envelope. */
    MALFORMED_RESPONSE;

    public static ApiErrorKind fromStatus(int status) {
        return switch (status) {
            case 400 -> BAD_REQUEST;
            case 401 -> UNAUTHENTICATED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 409 -> CONFLICT;
            case 413 -> TOO_LARGE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 429 -> RATE_LIMITED;
            default -> status >= 500 ? SERVER_ERROR : BAD_REQUEST;
        };
    }

    /** True when retrying the identical request could plausibly succeed without user action. */
    public boolean transientFailure() {
        return this == NETWORK || this == SERVER_ERROR || this == RATE_LIMITED;
    }

    /** True when the stored credential needs attention before anything else will work. */
    public boolean credentialProblem() {
        return this == UNAUTHENTICATED || this == FORBIDDEN;
    }
}
