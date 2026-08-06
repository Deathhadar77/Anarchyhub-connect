package org.anarchyhub.connect.core.auth;

/**
 * Every scope AnarchyHub defines, and which kind of token may carry it.
 *
 * <p>The personal/clan split is not cosmetic. {@code vouches:read} on a clan token means
 * every vouch written in that clan; the same spelling on a personal token would have to
 * mean vouches about you, which is a different set of rows. That is why the two
 * vocabularies are separate here rather than merged into one list of strings.
 *
 * <p>Shared scopes read what a signed-out visitor can already read, so either kind of token
 * may hold them.
 */
public enum Scope {

    ME_READ("me:read", Kind.PERSONAL),
    ME_WRITE("me:write", Kind.PERSONAL),
    ME_CLANS("me:clans", Kind.PERSONAL),
    ME_VOUCHES("me:vouches", Kind.PERSONAL),
    ME_APPLICATIONS("me:applications", Kind.PERSONAL),
    ME_POSTS("me:posts", Kind.PERSONAL),
    ME_POSTS_WRITE("me:posts:write", Kind.PERSONAL),
    /**
     * Separate from {@link #ME_POSTS_WRITE} on purpose. A token that writes to your own
     * timeline and one that turns up under other people's posts are not the same thing to
     * agree to, so a credential can hold either without the other.
     */
    ME_COMMENTS_WRITE("me:comments:write", Kind.PERSONAL),
    ME_MEDIA_WRITE("me:media:write", Kind.PERSONAL),
    ME_FEED("me:feed", Kind.PERSONAL),
    ME_CONNECTIONS("me:connections", Kind.PERSONAL),
    ME_NOTIFICATIONS("me:notifications", Kind.PERSONAL),
    ME_NOTIFICATIONS_WRITE("me:notifications:write", Kind.PERSONAL),

    CLAN_READ("clan:read", Kind.CLAN),
    ROSTER_READ("roster:read", Kind.CLAN),
    APPLICATIONS_READ("applications:read", Kind.CLAN),
    APPLICATIONS_WRITE("applications:write", Kind.CLAN),
    EVENTS_READ("events:read", Kind.CLAN),
    VOUCHES_READ("vouches:read", Kind.CLAN),

    DIRECTORY_READ("directory:read", Kind.SHARED),
    POSTS_READ("posts:read", Kind.SHARED);

    public enum Kind { PERSONAL, CLAN, SHARED }

    private final String wireName;
    private final Kind kind;

    Scope(String wireName, Kind kind) {
        this.wireName = wireName;
        this.kind = kind;
    }

    /** The exact string the API uses, which is what appears in a 403 message. */
    public String wireName() {
        return wireName;
    }

    public Kind kind() {
        return kind;
    }

    public boolean availableTo(TokenKind tokenKind) {
        return switch (kind) {
            case SHARED -> true;
            case PERSONAL -> tokenKind == TokenKind.PERSONAL;
            case CLAN -> tokenKind == TokenKind.CLAN;
        };
    }

    public static Scope byWireName(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        for (Scope scope : values()) {
            if (scope.wireName.equals(trimmed)) {
                return scope;
            }
        }
        return null;
    }
}
