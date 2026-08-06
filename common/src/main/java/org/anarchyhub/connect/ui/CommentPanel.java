package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.api.AnarchyHubClient;
import org.anarchyhub.connect.core.auth.Credential;

import java.util.Optional;

/**
 * Writes one comment, or one reply to a comment.
 *
 * <p>Those are the same screen because they are the same act: AnarchyHub separates them by a
 * single optional argument naming the comment being answered, and nothing else about writing
 * one differs. The only visible difference is the heading, which says who is being answered so
 * that a reply written from here cannot land under the wrong person by surprise.
 *
 * <p>Enter breaks the line and the button posts, matching {@link ComposePanel}. A comment is
 * capped at a third of a post's length and counts against thirty an hour shared with the
 * website, so the count is shown while typing rather than discovered on refusal.
 */
public final class CommentPanel extends Panel {

    private static final int KEY_ESCAPE = 256;
    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_ENTER = 257;
    private static final int KEY_NUMPAD_ENTER = 335;

    private static final int BODY_BOX_HEIGHT = 74;
    private static final int LINE_HEIGHT = 9;

    private final String postId;
    private final String parentId;
    private final String answering;
    private final Panel returnTo;
    private final Runnable onPosted;

    private final StringBuilder text = new StringBuilder();

    private volatile boolean sending;
    private volatile boolean posted;
    private volatile String status;
    private volatile boolean statusIsError;
    private volatile boolean needsRelayout;

    /**
     * @param parentId  the comment being answered, or null to comment on the post itself
     * @param answering the handle being answered, shown in the heading; null when commenting
     * @param onPosted  run once the write succeeds, so the thread behind this reloads
     */
    public CommentPanel(String postId, String parentId, String answering, Panel returnTo,
                        Runnable onPosted) {
        this.postId = postId;
        this.parentId = parentId;
        this.answering = answering;
        this.returnTo = returnTo;
        this.onPosted = onPosted;
    }

    @Override
    protected boolean hasSidebar() {
        return false;
    }

    @Override
    protected String subtitle() {
        return answering == null ? "New comment" : "Replying to " + answering;
    }

    @Override
    protected void build() {
        int buttonY = footerTop();

        Control back = add(new Control(posted ? "Done" : "Cancel", () -> navigateTo(returnTo)));
        back.x = contentLeft();
        back.y = buttonY;
        back.width = 70;
        back.height = 18;

        Control send = add(new Control(sending ? "Posting..." : "Post", this::submit).primary());
        send.x = left + width - Theme.PAD - 70;
        send.y = buttonY;
        send.width = 70;
        send.height = 18;
        send.enabled = !sending && !posted && !text.toString().isBlank();
    }

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        if (needsRelayout) {
            // Set from a network thread, applied here on the render thread — the same reason
            // ComposePanel defers it: rebuilding controls mid-draw races the draw itself.
            needsRelayout = false;
            relayout();
        }

        int x = contentLeft();
        int fullWidth = contentWidth();
        int y = contentTop();

        int used = text.length();
        canvas.text(answering == null ? "Your comment" : "Your reply", x, y, Theme.TEXT_MUTED);
        canvas.textRight(used + " / " + AnarchyHubClient.MAX_COMMENT_LENGTH, x + fullWidth, y,
                used > AnarchyHubClient.MAX_COMMENT_LENGTH ? Theme.DANGER : Theme.TEXT_DIM);
        y += canvas.lineHeight() + Theme.GAP_TIGHT;

        canvas.rect(x, y, fullWidth, BODY_BOX_HEIGHT, Theme.PANEL_RAISED);
        canvas.fill(x, y + BODY_BOX_HEIGHT - 1, x + fullWidth, y + BODY_BOX_HEIGHT,
                text.isEmpty() ? Theme.BORDER : Theme.ACCENT);

        if (text.isEmpty()) {
            canvas.text("Type here. Enter starts a new line, Ctrl+V pastes.",
                    x + Theme.GAP, y + Theme.GAP, Theme.TEXT_DIM);
        } else {
            java.util.List<String> written =
                    canvas.wrap(text.toString(), fullWidth - Theme.GAP * 2);
            int maxLines = (BODY_BOX_HEIGHT - Theme.GAP) / (canvas.lineHeight() + 1);
            int start = Math.max(0, written.size() - maxLines);
            for (int i = start; i < written.size(); i++) {
                canvas.text(written.get(i), x + Theme.GAP,
                        y + Theme.GAP + (i - start) * (canvas.lineHeight() + 1), Theme.TEXT);
            }
        }
        y += BODY_BOX_HEIGHT + Theme.GAP;

        if (status != null) {
            canvas.text(canvas.truncate(status, fullWidth), x, y,
                    statusIsError ? Theme.DANGER : Theme.SUCCESS);
        }
    }

    private void submit() {
        if (sending || posted || text.toString().isBlank()) {
            return;
        }
        ModSession session = ModSession.get();
        Optional<Credential> personal = session.personal();
        if (personal.isEmpty()) {
            statusIsError = true;
            status = "Commenting needs your personal token.";
            return;
        }

        sending = true;
        statusIsError = false;
        status = "Posting...";
        relayout();

        session.client().createComment(personal.get(), postId, text.toString(), parentId)
                .thenAccept(result -> {
                    if (!result.ok()) {
                        finish(true, result.errorMessage());
                        return;
                    }
                    posted = true;
                    finish(false, answering == null ? "Comment posted." : "Reply posted.");
                    if (onPosted != null) {
                        onPosted.run();
                    }
                })
                .exceptionally(thrown -> {
                    finish(true, "Could not reach AnarchyHub.");
                    return null;
                });
    }

    private void finish(boolean error, String message) {
        sending = false;
        statusIsError = error;
        status = message;
        needsRelayout = true;
    }

    @Override
    public boolean charTyped(char typedChar) {
        if (sending || posted || typedChar < ' '
                || text.length() >= AnarchyHubClient.MAX_COMMENT_LENGTH) {
            return false;
        }
        text.append(typedChar);
        status = null;
        relayout();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode) {
        if (keyCode == KEY_ESCAPE) {
            navigateTo(returnTo);
            return true;
        }
        if (sending || posted) {
            return false;
        }
        if (keyCode == KEY_BACKSPACE) {
            if (!text.isEmpty()) {
                text.deleteCharAt(text.length() - 1);
                status = null;
                relayout();
            }
            return true;
        }
        if (keyCode == KEY_ENTER || keyCode == KEY_NUMPAD_ENTER) {
            if (text.length() < AnarchyHubClient.MAX_COMMENT_LENGTH) {
                text.append('\n');
                status = null;
                relayout();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean pasteText(String pasted) {
        if (sending || posted || pasted == null || pasted.isBlank()) {
            return false;
        }
        int room = AnarchyHubClient.MAX_COMMENT_LENGTH - text.length();
        String cleaned = pasted.replace("\r\n", "\n").replace('\r', '\n').strip();
        text.append(cleaned, 0, Math.min(cleaned.length(), Math.max(0, room)));
        status = null;
        relayout();
        return true;
    }
}
