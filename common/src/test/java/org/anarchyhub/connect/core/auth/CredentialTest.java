package org.anarchyhub.connect.core.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialTest {

    /** Twelve characters, which is the length the API documents for the middle part. */
    private static final String PREFIX = "abcdef123456";

    @Test
    void acceptsASecretWithUnderscoresInIt() {
        // The real shape that was refused: only the first two underscores separate anything,
        // and the secret is opaque and carries its own. Splitting on all of them counted five
        // parts, saw that five is not three, and turned a good token away at the door.
        Credential.Parsed parsed = Credential.parse(
                "ahub_" + PREFIX + "_r4bBV_2abggHgdz_Ua2995LL-QwvWWB", TokenKind.PERSONAL);

        assertTrue(parsed.ok(), parsed.problem());
        assertEquals(PREFIX, parsed.credential().prefix());
    }

    @Test
    void keepsTheWholeSecretRatherThanTheFirstPieceOfIt() {
        String token = "ahub_" + PREFIX + "_aaa_bbb_ccc";
        Credential credential = Credential.parse(token, TokenKind.PERSONAL).credential();

        // Anything less than the whole value would authenticate as nothing at all.
        assertEquals(token, credential.secret());
        assertEquals("Bearer " + token, credential.headerValue());
    }

    @Test
    void showsOnlyThePrefixWhenMasked() {
        Credential credential = Credential
                .parse("ahub_" + PREFIX + "_secret_with_parts", TokenKind.PERSONAL)
                .credential();

        String masked = credential.masked();
        assertTrue(masked.contains(PREFIX), masked);
        assertFalse(masked.contains("secret_with_parts"), "the secret must never be shown");
    }

    @Test
    void stillRefusesSomethingWithNoSecretAtAll() {
        assertFalse(Credential.parse("ahub_" + PREFIX, TokenKind.PERSONAL).ok());
    }

    @Test
    void stillRefusesTheWrongNamespace() {
        assertFalse(Credential.parse("ghp_" + PREFIX + "_secret", TokenKind.PERSONAL).ok());
    }

    @Test
    void stillRefusesAPrefixOfTheWrongLength() {
        assertFalse(Credential.parse("ahub_tooshort_secret", TokenKind.PERSONAL).ok());
    }

    @Test
    void acceptsAValuePastedWithItsHeaderStillAttached() {
        assertTrue(Credential.parse("Bearer ahub_" + PREFIX + "_a_b", TokenKind.PERSONAL).ok());
    }

    @Test
    void refusesSomethingWithSpacesInTheMiddle() {
        assertFalse(Credential.parse("ahub_" + PREFIX + "_se cret", TokenKind.PERSONAL).ok());
    }
}
