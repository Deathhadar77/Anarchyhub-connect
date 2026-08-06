package org.anarchyhub.connect.core.auth;

import java.util.Objects;

/**
 * One AnarchyHub token, held in memory for as long as it is the active credential.
 *
 * <p>Tokens are shaped {@code ahub_<prefix>_<secret>}: a namespace, a twelve character
 * prefix identifying which token it is, and the secret. Only the prefix is ever shown or
 * written to a log. {@link #toString()} is overridden for the same reason — the commonest
 * way a secret escapes is a debug print of the object that happens to hold it, and a record
 * would have generated exactly that.
 */
public final class Credential {

    public static final String NAMESPACE = "ahub";
    private static final int PREFIX_LENGTH = 12;

    private final String raw;
    private final TokenKind kind;

    private Credential(String raw, TokenKind kind) {
        this.raw = raw;
        this.kind = kind;
    }

    /**
     * Builds a credential from user input, or reports why the text cannot be one.
     *
     * <p>Shape is checked locally so an obviously wrong paste is refused instantly instead
     * of spending one of the sixty failed authentications per minute the API allows.
     */
    public static Parsed parse(String input, TokenKind kind) {
        if (input == null || input.isBlank()) {
            return Parsed.invalid("Enter a token.");
        }
        String trimmed = input.trim();
        if (trimmed.startsWith("Bearer ")) {
            trimmed = trimmed.substring("Bearer ".length()).trim();
        }
        if (trimmed.chars().anyMatch(Character::isWhitespace)) {
            return Parsed.invalid("A token has no spaces in it. Check what you pasted.");
        }
        // Split into at most three, because only the first two underscores are structural.
        // The secret is opaque and routinely contains underscores of its own; splitting on
        // every one of them counted those as extra parts and refused a perfectly good token.
        String[] parts = trimmed.split("_", 3);
        if (parts.length != 3) {
            return Parsed.invalid("A token looks like ahub_<prefix>_<secret>. This does not.");
        }
        if (!NAMESPACE.equals(parts[0])) {
            return Parsed.invalid("A token starts with " + NAMESPACE + "_. This starts with " + parts[0] + "_.");
        }
        if (parts[1].length() != PREFIX_LENGTH) {
            return Parsed.invalid("The middle part of a token is " + PREFIX_LENGTH
                    + " characters. This one is " + parts[1].length() + ".");
        }
        if (parts[2].isEmpty()) {
            return Parsed.invalid("This token has no secret part.");
        }
        return Parsed.valid(new Credential(trimmed, kind));
    }

    /** Trusted path for a value already validated once and persisted. */
    public static Credential ofStored(String raw, TokenKind kind) {
        return new Credential(Objects.requireNonNull(raw), Objects.requireNonNull(kind));
    }

    /** The full value. Only the transport calls this, and only to build the header. */
    public String secret() {
        return raw;
    }

    public String headerValue() {
        return "Bearer " + raw;
    }

    public TokenKind kind() {
        return kind;
    }

    /** The twelve character prefix — safe to show, log and store beside a profile name. */
    public String prefix() {
        // Limit 3 for the same reason parse does it: underscores inside the secret are not
        // separators, and counting them here would mask a valid token as "unknown".
        String[] parts = raw.split("_", 3);
        return parts.length == 3 ? parts[1] : "unknown";
    }

    /** What the GUI shows in place of the token, once saved. */
    public String masked() {
        return NAMESPACE + "_" + prefix() + "_" + "•".repeat(16);
    }

    @Override
    public String toString() {
        // Never the secret. This class is held by services that get logged on failure.
        return "Credential[" + kind + " " + NAMESPACE + "_" + prefix() + "_***]";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Credential c && raw.equals(c.raw) && kind == c.kind;
    }

    @Override
    public int hashCode() {
        return Objects.hash(raw, kind);
    }

    /** Outcome of parsing user input: a credential, or a sentence explaining what is wrong. */
    public record Parsed(Credential credential, String problem) {

        static Parsed valid(Credential credential) {
            return new Parsed(credential, null);
        }

        static Parsed invalid(String problem) {
            return new Parsed(null, problem);
        }

        public boolean ok() {
            return credential != null;
        }
    }
}
