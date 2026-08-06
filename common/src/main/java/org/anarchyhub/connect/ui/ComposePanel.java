package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.api.AnarchyHubClient;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.http.ApiResult;
import org.anarchyhub.connect.core.media.ImageCompressor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;

/**
 * Writes a post, optionally with your latest Minecraft screenshot attached.
 *
 * <p>Posting through a token is the same act as posting in a browser: the same length rules,
 * the same spam and repeat guards, the same moderation, and the same six an hour on the same
 * counter. Holding a token is a more convenient way to post rather than a second allowance,
 * so this screen makes no attempt to work around any of it — a refusal is shown as sent.
 *
 * <p>An image is two requests, deliberately. The upload happens first and answers with a path;
 * that path is then sent as the post's attachment. An image and a post can each be refused for
 * their own reasons, and one combined request could not say which half to fix.
 */
public final class ComposePanel extends Panel {

    private static final int KEY_ESCAPE = 256;
    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_ENTER = 257;
    private static final int KEY_NUMPAD_ENTER = 335;

    private final Panel returnTo;
    private final StringBuilder text = new StringBuilder();

    /** How long a poll stays open, cycled by clicking the duration control. */
    private static final int[] POLL_DURATIONS = {60, 360, 1440, 10080};
    private static final int KEY_TAB = 258;
    /** Minecraft's font line height. Needed in build(), where no Canvas exists yet. */
    private static final int LINE_HEIGHT = 9;
    private static final int BODY_BOX_HEIGHT = 74;

    private Path screenshot;
    private boolean attach;
    private boolean sending;

    private boolean poll;
    private final List<StringBuilder> pollOptions = new ArrayList<>(
            List.of(new StringBuilder(), new StringBuilder()));
    private int pollDuration = POLL_DURATIONS[2];
    /** 0 is the post body; 1 and up are poll options. */
    private int focus;

    private volatile String status;
    private volatile boolean statusIsError;
    private volatile String postedUrl;
    private volatile boolean needsRelayout;

    public ComposePanel(Panel returnTo) {
        this.returnTo = returnTo;
        this.screenshot = newestScreenshot();
    }

    @Override
    protected boolean hasSidebar() {
        return false;
    }

    @Override
    protected String subtitle() {
        return "New post";
    }

    @Override
    protected void build() {
        int x = contentLeft();
        int fullWidth = contentWidth();

        int optionsTop = contentTop() + LINE_HEIGHT + Theme.GAP_TIGHT + BODY_BOX_HEIGHT + Theme.GAP;

        if (poll) {
            // One row per option; the field itself is drawn, these controls just take focus.
            for (int i = 0; i < pollOptions.size(); i++) {
                int index = i;
                Control option = add(new Control("", () -> {
                    focus = index + 1;
                    relayout();
                }));
                option.x = x;
                option.y = optionsTop + Theme.GAP_WIDE + i * 20;
                option.width = fullWidth - 22;
                option.height = 16;
                option.enabled = !sending;
            }

            if (pollOptions.size() < AnarchyHubClient.MAX_POLL_OPTIONS) {
                Control more = add(new Control("+", () -> {
                    pollOptions.add(new StringBuilder());
                    focus = pollOptions.size();
                    relayout();
                }));
                more.x = x + fullWidth - 18;
                more.y = optionsTop + Theme.GAP_WIDE
                        + (pollOptions.size() - 1) * 20;
                more.width = 18;
                more.height = 16;
                more.enabled = !sending;
            }

            Control duration = add(new Control(describeDuration(pollDuration), () -> {
                pollDuration = nextDuration(pollDuration);
                relayout();
            }));
            duration.x = x;
            duration.y = optionsTop + Theme.GAP_WIDE + pollOptions.size() * 20 + Theme.GAP_TIGHT;
            duration.width = 90;
            duration.height = 16;
            duration.enabled = !sending;
        }

        int toggleY = contentBottom() - 22;

        Control pollToggle = add(new Control(poll ? "Poll on" : "Add poll", () -> {
            poll = !poll;
            focus = 0;
            relayout();
        }));
        pollToggle.x = x;
        pollToggle.y = toggleY;
        pollToggle.width = 70;
        pollToggle.height = 18;
        pollToggle.active = poll;
        pollToggle.enabled = !sending;

        if (screenshot != null) {
            Control toggle = add(new Control(
                    attach ? "Screenshot attached" : "Attach latest screenshot",
                    () -> {
                        attach = !attach;
                        relayout();
                    }));
            toggle.x = x + 70 + Theme.GAP;
            toggle.y = toggleY;
            toggle.width = Math.min(170, fullWidth - 70 - Theme.GAP);
            toggle.height = 18;
            toggle.active = attach;
            toggle.enabled = !sending;
        }

        int buttonY = footerTop();

        Control back = add(new Control(postedUrl == null ? "Cancel" : "Done",
                () -> navigateTo(returnTo)));
        back.x = x;
        back.y = buttonY;
        back.width = 70;
        back.height = 18;

        Control send = add(new Control(sending ? "Posting..." : "Post", this::submit).primary());
        send.x = left + width - Theme.PAD - 70;
        send.y = buttonY;
        send.width = 70;
        send.height = 18;
        // Blank rather than empty: a body of nothing but newlines is refused by the server
        // anyway, and a Post button that lights up for it only invites the refusal.
        send.enabled = !sending && !text.toString().isBlank() && postedUrl == null;
    }

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        if (needsRelayout) {
            // finish() runs on a network thread, where rebuilding the controls would race the
            // draw that is reading them, so it only asks. Here is the render thread, and this
            // is what lets the Post button come back to life after a refusal instead of
            // staying stuck on "Posting..." until the screen is reopened.
            needsRelayout = false;
            relayout();
        }

        int x = contentLeft();
        int fullWidth = contentWidth();
        int y = contentTop();

        int used = text.length();
        canvas.text("Your post", x, y, Theme.TEXT_MUTED);
        canvas.textRight(used + " / " + AnarchyHubClient.MAX_POST_LENGTH, x + fullWidth, y,
                used > AnarchyHubClient.MAX_POST_LENGTH ? Theme.DANGER : Theme.TEXT_DIM);
        y += canvas.lineHeight() + Theme.GAP_TIGHT;

        int boxHeight = BODY_BOX_HEIGHT;
        canvas.rect(x, y, fullWidth, boxHeight, Theme.PANEL_RAISED);
        canvas.fill(x, y + boxHeight - 1, x + fullWidth, y + boxHeight,
                focus == 0 ? Theme.ACCENT : (text.isEmpty() ? Theme.BORDER : Theme.TEXT_DIM));

        if (text.isEmpty()) {
            canvas.text("Type here. Enter starts a new line, Ctrl+V pastes.",
                    x + Theme.GAP, y + Theme.GAP, Theme.TEXT_DIM);
        } else {
            List<String> lines = canvas.wrap(text.toString(), fullWidth - Theme.GAP * 2);
            int maxLines = (boxHeight - Theme.GAP) / (canvas.lineHeight() + 1);
            // Show the end while typing, the way a text box scrolls with the caret.
            int start = Math.max(0, lines.size() - maxLines);
            for (int i = start; i < lines.size(); i++) {
                canvas.text(lines.get(i), x + Theme.GAP,
                        y + Theme.GAP + (i - start) * (canvas.lineHeight() + 1), Theme.TEXT);
            }
        }
        y += boxHeight + Theme.GAP;

        if (poll) {
            canvas.text("Poll", x, y, Theme.TEXT_MUTED);
            for (int i = 0; i < pollOptions.size(); i++) {
                int rowY = y + Theme.GAP_WIDE + i * 20;
                boolean focused = focus == i + 1;
                String value = pollOptions.get(i).toString();

                canvas.rect(x, rowY, fullWidth - 22, 16, Theme.PANEL_RAISED);
                canvas.fill(x, rowY + 15, x + fullWidth - 22, rowY + 16,
                        focused ? Theme.ACCENT : Theme.BORDER);
                canvas.text(value.isEmpty() ? "Option " + (i + 1)
                                : canvas.truncate(value, fullWidth - 30),
                        x + Theme.GAP_TIGHT, rowY + 4,
                        value.isEmpty() ? Theme.TEXT_DIM : Theme.TEXT);
            }
            y += Theme.GAP_WIDE + pollOptions.size() * 20 + 16 + Theme.GAP_WIDE;
        }

        if (status != null) {
            canvas.text(canvas.truncate(status, fullWidth), x, y,
                    statusIsError ? Theme.DANGER : Theme.SUCCESS);
        } else if (screenshot == null) {
            canvas.text("No screenshots found. Press F2 in game to take one.", x, y,
                    Theme.TEXT_DIM);
        } else {
            canvas.text(canvas.truncate(screenshot.getFileName().toString(), fullWidth), x, y,
                    attach ? Theme.TEXT_MUTED : Theme.TEXT_DIM);
        }
    }

    /** The most recent image in Minecraft's screenshots folder, or null when there is none. */
    private Path newestScreenshot() {
        Path folder = ModSession.get().screenshotsDirectory();
        if (!Files.isDirectory(folder)) {
            return null;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase();
                        return name.endsWith(".png") || name.endsWith(".jpg")
                                || name.endsWith(".jpeg");
                    })
                    .max(Comparator.comparingLong(path -> path.toFile().lastModified()))
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private void submit() {
        if (sending || text.toString().isBlank()) {
            return;
        }
        ModSession session = ModSession.get();
        Optional<Credential> personal = session.personal();
        if (personal.isEmpty()) {
            statusIsError = true;
            status = "No personal token set up.";
            return;
        }
        Credential credential = personal.get();

        sending = true;
        statusIsError = false;
        status = attach ? "Preparing screenshot..." : "Posting...";
        relayout();

        if (!attach || screenshot == null) {
            send(session, credential, null);
            return;
        }

        Path file = screenshot;
        // Reading a 4K screenshot and re-encoding it is a few hundred milliseconds of work.
        // Inline, that is a visible freeze between pressing Post and anything happening, so
        // it runs off the render thread like every other part of sending does.
        CompletableFuture.supplyAsync(() -> readAndShrink(file))
                .thenCompose(upload -> {
                    status = "Uploading screenshot...";
                    return session.client()
                            .uploadImage(credential, upload.bytes(), upload.contentType());
                })
                .thenAccept(result -> {
                    if (!result.ok()) {
                        finish(true, result.errorMessage());
                        return;
                    }
                    String path = result.value().orElse(null);
                    if (path == null) {
                        finish(true, "The upload did not return an image path.");
                        return;
                    }
                    status = "Posting...";
                    send(session, credential, path);
                })
                .exceptionally(this::uploadFailed);
    }

    /** Reads the screenshot and brings it under the ceiling. Never call on the render thread. */
    private static ImageCompressor.Upload readAndShrink(Path file) {
        String contentType = file.getFileName().toString().toLowerCase().endsWith(".png")
                ? "image/png" : "image/jpeg";
        try {
            return ImageCompressor.prepare(Files.readAllBytes(file), contentType);
        } catch (IOException e) {
            throw new CompletionException(e);
        }
    }

    /**
     * Separates a failure that never reached the network from one that did, so an image this
     * mod could not shrink is not reported as AnarchyHub being unreachable.
     */
    private Void uploadFailed(Throwable thrown) {
        Throwable cause = thrown instanceof CompletionException ? thrown.getCause() : thrown;
        if (cause instanceof IOException && cause.getMessage() != null) {
            finish(true, cause.getMessage());
            return null;
        }
        return crashed(thrown);
    }

    private void send(ModSession session, Credential credential, String imageUrl) {
        List<String> answers = poll
                ? pollOptions.stream().map(StringBuilder::toString).toList()
                : List.of();
        session.client().createPost(credential, text.toString(), imageUrl, answers,
                        poll ? pollDuration : 0)
                .thenAccept(result -> {
                    if (!result.ok()) {
                        finish(true, result.errorMessage());
                        return;
                    }
                    postedUrl = result.value().map(post -> post.webUrl(ModSession.SITE_URL))
                            .orElse(null);
                    finish(false, "Posted.");
                }).exceptionally(this::crashed);
    }

    private void finish(boolean error, String message) {
        sending = false;
        statusIsError = error;
        status = message;
        needsRelayout = true;
    }

    private Void crashed(Throwable thrown) {
        finish(true, "Could not reach AnarchyHub.");
        return null;
    }

    /** The buffer keystrokes currently go to. */
    private StringBuilder focused() {
        if (focus == 0 || focus > pollOptions.size()) {
            return text;
        }
        return pollOptions.get(focus - 1);
    }

    private int focusedLimit() {
        return focus == 0 ? AnarchyHubClient.MAX_POST_LENGTH
                : AnarchyHubClient.MAX_POLL_OPTION_LENGTH;
    }

    @Override
    public boolean charTyped(char typedChar) {
        if (sending || postedUrl != null || typedChar < ' ') {
            return false;
        }
        StringBuilder target = focused();
        if (target.length() >= focusedLimit()) {
            return false;
        }
        target.append(typedChar);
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
        if (sending || postedUrl != null) {
            return false;
        }
        if (keyCode == KEY_TAB) {
            // Cycles body then each poll option, so the whole form is reachable from the keys.
            int fields = poll ? pollOptions.size() + 1 : 1;
            focus = (focus + 1) % fields;
            relayout();
            return true;
        }
        if (keyCode == KEY_BACKSPACE) {
            StringBuilder target = focused();
            if (!target.isEmpty()) {
                target.deleteCharAt(target.length() - 1);
                status = null;
                relayout();
            }
            return true;
        }
        if (keyCode == KEY_ENTER || keyCode == KEY_NUMPAD_ENTER) {
            // Enter breaks the line and never posts; the button is the only way to send.
            // A composer that posts on Enter cannot write a post with two lines in it, and
            // sends half of one every time somebody reaches for the return key by habit.
            // Poll options are single line by nature, so there it is swallowed rather than used.
            if (focus == 0 && text.length() < AnarchyHubClient.MAX_POST_LENGTH) {
                text.append('\n');
                status = null;
                relayout();
            }
            return true;
        }
        return false;
    }

    private static String describeDuration(int minutes) {
        if (minutes < 60) {
            return minutes + " minutes";
        }
        if (minutes < 1440) {
            return (minutes / 60) + " hours";
        }
        int days = minutes / 1440;
        return days == 1 ? "1 day" : days + " days";
    }

    private static int nextDuration(int current) {
        for (int i = 0; i < POLL_DURATIONS.length; i++) {
            if (POLL_DURATIONS[i] == current) {
                return POLL_DURATIONS[(i + 1) % POLL_DURATIONS.length];
            }
        }
        return POLL_DURATIONS[0];
    }

    @Override
    public boolean pasteText(String pasted) {
        if (sending || postedUrl != null || pasted == null || pasted.isBlank()) {
            return false;
        }
        StringBuilder target = focused();
        int room = focusedLimit() - target.length();
        // The body keeps the line breaks it is given, now that it can hold them; a poll
        // option is one line by nature, so newlines there stay flattened to spaces.
        String cleaned = focus == 0
                ? pasted.replace("\r\n", "\n").replace('\r', '\n').strip()
                : pasted.replace('\n', ' ').replace('\r', ' ').trim();
        target.append(cleaned, 0, Math.min(cleaned.length(), Math.max(0, room)));
        status = null;
        relayout();
        return true;
    }
}
