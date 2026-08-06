package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.auth.TokenKind;

/**
 * Where a token is pasted, tested and saved.
 *
 * <p>The token is checked against the API before it is stored, so a bad paste is caught here
 * rather than surfacing as a puzzling failure three screens later. Which endpoint proves it
 * depends on the kind: {@code /me} for a personal token, {@code /clan} for a clan one.
 */
public final class SetupPanel extends Panel {

    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_DELETE = 261;

    private final StringBuilder typed = new StringBuilder();
    private TokenKind kind;
    private final Panel returnTo;
    private boolean revealed;
    private boolean testing;

    /** Straight from the dashboard, to set up a personal token and go back there. */
    public SetupPanel() {
        this(TokenKind.PERSONAL, null);
    }

    /**
     * Opened to change one particular token, returning where it was opened from.
     *
     * @param kind     which token to start on, so settings can ask for the one that was clicked
     * @param returnTo where Back goes, or null for the dashboard
     */
    public SetupPanel(TokenKind kind, Panel returnTo) {
        this.kind = kind;
        this.returnTo = returnTo;
    }

    /** Written from an API callback thread and read while drawing. */
    private volatile String status;
    private volatile boolean statusIsError;

    @Override
    protected boolean hasSidebar() {
        return false;
    }

    @Override
    protected String subtitle() {
        return "Connect your account";
    }

    @Override
    protected void build() {
        int x = contentLeft();
        int fullWidth = contentWidth();

        // Token kind, as two halves of one control rather than a dropdown: there are exactly
        // two options and both should be visible without a click.
        int halfWidth = (fullWidth - Theme.GAP) / 2;
        int kindY = contentTop() + 22;

        Control personal = add(new Control("Personal", () -> selectKind(TokenKind.PERSONAL)));
        personal.x = x;
        personal.y = kindY;
        personal.width = halfWidth;
        personal.height = 18;
        personal.active = kind == TokenKind.PERSONAL;

        Control clan = add(new Control("Clan", () -> selectKind(TokenKind.CLAN)));
        clan.x = x + halfWidth + Theme.GAP;
        clan.y = kindY;
        clan.width = halfWidth;
        clan.height = 18;
        clan.active = kind == TokenKind.CLAN;

        int fieldY = kindY + 22 + 18;
        Control reveal = add(new Control(revealed ? "Hide" : "Show", () -> revealed = !revealed));
        reveal.x = x + fullWidth - 44;
        reveal.y = fieldY - 15;
        reveal.width = 44;
        reveal.height = 13;
        reveal.enabled = !typed.isEmpty();

        int buttonY = footerTop();
        Control back = add(new Control("Back", () -> navigateTo(returnTo != null ? returnTo
                : new DashboardPanel(ModSession.get().dashboardState()))));
        back.x = x;
        back.y = buttonY;
        back.width = 70;
        back.height = 18;

        Control save = add(new Control(testing ? "Checking..." : "Test and save",
                this::testAndSave).primary());
        save.x = x + fullWidth - 96;
        save.y = buttonY;
        save.width = 96;
        save.height = 18;
        save.enabled = !testing && !typed.isEmpty();
    }

    private void selectKind(TokenKind next) {
        kind = next;
        status = null;
        relayout();
    }

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        int x = contentLeft();
        int fullWidth = contentWidth();
        int y = contentTop();

        canvas.text("Token type", x, y, Theme.TEXT_MUTED);

        int fieldY = y + 22 + 18 + 5;
        canvas.text("Token", x, fieldY - 15, Theme.TEXT_MUTED);

        // The field is a filled rectangle with a rule under it, not a bevelled box.
        canvas.rect(x, fieldY, fullWidth, 20, Theme.PANEL_RAISED);
        canvas.fill(x, fieldY + 19, x + fullWidth, fieldY + 20,
                typed.isEmpty() ? Theme.BORDER : Theme.ACCENT);

        String shown = displayText();
        if (shown.isEmpty()) {
            canvas.text("Paste your token here  (Ctrl+V)", x + Theme.GAP, fieldY + 6,
                    Theme.TEXT_DIM);
        } else {
            canvas.text(canvas.truncate(shown, fullWidth - Theme.GAP * 2), x + Theme.GAP,
                    fieldY + 6, Theme.TEXT);
        }

        int noteY = fieldY + 30;
        String message = status;
        if (message != null) {
            canvas.text(canvas.truncate(message, fullWidth), x, noteY,
                    statusIsError ? Theme.DANGER : Theme.SUCCESS);
        } else {
            canvas.text(kind == TokenKind.PERSONAL
                            ? "Settings -> Security and account access -> API tokens"
                            : "Mint a clan token from the clan dashboard or your settings",
                    x, noteY, Theme.TEXT_DIM);
        }

        canvas.text("Stored on this PC only. Never sent to a Minecraft server.",
                x, noteY + 14, Theme.TEXT_DIM);
    }

    /**
     * Masked by default. A token is a password, and this screen is the one most likely to be
     * open while somebody is screen sharing to ask for help.
     */
    private String displayText() {
        if (typed.isEmpty() || revealed) {
            return typed.toString();
        }
        String raw = typed.toString();
        int secondUnderscore = raw.indexOf('_', raw.indexOf('_') + 1);
        if (secondUnderscore <= 0) {
            return "*".repeat(raw.length());
        }
        // Keep the namespace and prefix visible so a wrong paste is still recognisable.
        return raw.substring(0, secondUnderscore + 1)
                + "*".repeat(raw.length() - secondUnderscore - 1);
    }

    @Override
    public boolean charTyped(char typedChar) {
        if (typedChar < ' ' || typedChar == 127) {
            return false;
        }
        typed.append(typedChar);
        status = null;
        relayout();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode) {
        switch (keyCode) {
            case KEY_BACKSPACE -> {
                if (!typed.isEmpty()) {
                    typed.deleteCharAt(typed.length() - 1);
                    status = null;
                    relayout();
                }
                return true;
            }
            case KEY_DELETE -> {
                typed.setLength(0);
                status = null;
                relayout();
                return true;
            }
            case KEY_ENTER -> {
                testAndSave();
                return true;
            }
            case KEY_ESCAPE -> {
                requestClose();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public boolean pasteText(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        // Trimmed because copying from a web page routinely brings a trailing newline.
        typed.append(text.trim());
        status = null;
        relayout();
        return true;
    }

    /**
     * Validates the shape locally, then proves the token against the API before saving it.
     *
     * <p>The local check matters: the API counts failed authentications separately at 60 per
     * minute per address, and spending that budget on obviously malformed pastes would lock
     * out the retry that actually works.
     */
    private void testAndSave() {
        if (testing || typed.isEmpty()) {
            return;
        }
        Credential.Parsed parsed = Credential.parse(typed.toString(), kind);
        if (!parsed.ok()) {
            statusIsError = true;
            status = parsed.problem();
            return;
        }

        ModSession session = ModSession.get();
        Credential credential = parsed.credential();
        testing = true;
        statusIsError = false;
        status = null;
        relayout();

        var check = kind == TokenKind.PERSONAL
                ? session.client().me(credential).thenApply(r -> r.map(user ->
                        user == null ? "your account" : user.displayName()))
                : session.client().clan(credential).thenApply(r -> r.map(clan ->
                        clan == null ? "your clan" : clan.displayName()));

        check.thenAccept(result -> {
            testing = false;
            if (result.ok()) {
                session.tokens().put(credential);
                String problem = session.tokens().save();
                statusIsError = problem != null;
                status = problem != null
                        ? problem
                        : "Connected as " + result.value().orElse("your account") + ".";
                if (problem == null) {
                    session.refreshAccount();
                }
            } else {
                statusIsError = true;
                status = result.errorMessage();
            }
        }).exceptionally(thrown -> {
            testing = false;
            statusIsError = true;
            status = "Could not reach AnarchyHub.";
            return null;
        });
    }
}
