package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.auth.TokenKind;

import java.util.Optional;

/**
 * Which tokens are set up, and the two things that can be done to each.
 *
 * <p>Both kinds are shown together whether or not they are set, because "you have no clan
 * token" is the answer to a question people actually arrive here with, and a screen that lists
 * only what exists cannot give it.
 *
 * <p>A token is never redisplayed. Only the twelve character prefix is kept in a readable form
 * — the rest is stored hashed by AnarchyHub and cannot be read back by anyone, this mod
 * included — so a token that has been lost is replaced here rather than recovered.
 */
public final class SettingsPanel extends Panel {

    private static final int KEY_ESCAPE = 256;
    /** One label, one value and a comfortable gap before the next pair. */
    private static final int ROW_HEIGHT = 40;
    private static final int BUTTON_WIDTH = 62;

    private final Panel returnTo;

    private String notice;
    private boolean noticeIsError;

    public SettingsPanel(Panel returnTo) {
        this.returnTo = returnTo;
    }

    @Override
    protected boolean hasSidebar() {
        return false;
    }

    @Override
    protected String subtitle() {
        return "Settings";
    }

    @Override
    protected void build() {
        ModSession session = ModSession.get();
        int right = left + width - Theme.PAD;
        int y = contentTop() + Theme.GAP_WIDE;

        for (TokenKind kind : TokenKind.values()) {
            boolean set = session != null && session.tokens().has(kind);

            Control change = add(new Control(set ? "Change" : "Set up",
                    () -> navigateTo(new SetupPanel(kind, this))));
            change.width = BUTTON_WIDTH;
            change.height = 16;
            change.y = y + 6;
            change.x = set ? right - BUTTON_WIDTH * 2 - Theme.GAP_TIGHT : right - BUTTON_WIDTH;
            change.enabled = session != null;

            if (set) {
                Control forget = add(new Control("Forget", () -> forget(kind)));
                forget.width = BUTTON_WIDTH;
                forget.height = 16;
                forget.y = y + 6;
                forget.x = right - BUTTON_WIDTH;
            }
            y += ROW_HEIGHT;
        }

        Control back = add(new Control("Back", () -> navigateTo(returnTo)).primary());
        back.x = contentLeft();
        back.y = footerTop();
        back.width = 70;
        back.height = 18;
    }

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        ModSession session = ModSession.get();
        int x = contentLeft();
        int fullWidth = contentWidth();
        int y = contentTop() + Theme.GAP_WIDE;

        // Room for the buttons on the right, so a long value is cut rather than drawn under them.
        int valueWidth = fullWidth - BUTTON_WIDTH * 2 - Theme.GAP_WIDE;

        for (TokenKind kind : TokenKind.values()) {
            canvas.text(kind.label() + " token", x, y, Theme.TEXT);

            Optional<Credential> held = session == null ? Optional.empty()
                    : session.tokens().get(kind);
            canvas.text(canvas.truncate(held.map(Credential::masked).orElse("Not set"),
                            valueWidth),
                    x, y + 12, held.isPresent() ? Theme.TEXT_MUTED : Theme.TEXT_DIM);
            y += ROW_HEIGHT;
        }

        canvas.divider(x, y, fullWidth);
        y += Theme.GAP_WIDE;

        if (notice != null) {
            canvas.text(canvas.truncate(notice, fullWidth), x, y,
                    noticeIsError ? Theme.DANGER : Theme.SUCCESS);
            y += canvas.lineHeight() + Theme.GAP_TIGHT;
        }

        canvas.text("A personal token answers about you. A clan token reads one clan.",
                x, y, Theme.TEXT_DIM);
        y += canvas.lineHeight() + 2;
        canvas.text("Neither is ever sent to a Minecraft server.", x, y, Theme.TEXT_DIM);

        if (session != null) {
            y += canvas.lineHeight() + 2;
            canvas.text(canvas.truncate("Stored in " + session.tokens().tokenFile(), fullWidth),
                    x, y, Theme.TEXT_DIM);
        }
    }

    /**
     * Drops one token and writes the file out without it.
     *
     * <p>Forgetting is local. It does not revoke anything, so a token that has leaked has to be
     * revoked in AnarchyHub's own settings as well — removing it here only stops this machine
     * from using it.
     */
    private void forget(TokenKind kind) {
        ModSession session = ModSession.get();
        if (session == null) {
            return;
        }
        session.tokens().clear(kind);
        String problem = session.tokens().save();
        noticeIsError = problem != null;
        notice = problem != null ? problem
                : kind.label() + " token forgotten. Revoke it in AnarchyHub if it leaked.";
        relayout();
    }

    @Override
    public boolean keyPressed(int keyCode) {
        if (keyCode == KEY_ESCAPE) {
            navigateTo(returnTo);
            return true;
        }
        return false;
    }
}
