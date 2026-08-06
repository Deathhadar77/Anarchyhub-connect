package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.model.Post;
import org.anarchyhub.connect.core.model.Social;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One post in full, with its comments.
 *
 * <p>The feed can only give a post one line. This is where the rest of it goes: the whole
 * body wrapped to the panel width, the author, the counts, and the comment thread underneath.
 */
public final class PostPanel extends Panel {

    /**
     * A single rendered line. Flattening everything to lines makes scrolling trivial.
     *
     * <p>{@code commentId} is what makes a line clickable: it names the comment the line
     * belongs to, so a click anywhere on a comment — its heading or any wrapped line of its
     * body — selects the same one. It is null for the post's own lines and the rules.
     */
    private record Line(String text, String trailing, int colour, boolean rule,
                        String commentId, int indent) {

        static Line of(String text, int colour) {
            return new Line(text, null, colour, false, null, 0);
        }

        /** A comment's own text, set in from the edge and tagged so a click can find it. */
        static Line ofComment(String text, int colour, String commentId, int indent) {
            return new Line(text, null, colour, false, commentId, indent);
        }

        /** A byline: the handle, then the age beside it in a quieter colour. */
        static Line byline(String handle, String when, String commentId, int indent) {
            return new Line(handle, when, Theme.TEXT_MUTED, false, commentId, indent);
        }

        /** A note inside a chain, threaded like a reply but belonging to no one comment. */
        static Line inChain(String text, int colour, int indent) {
            return new Line(text, null, colour, false, null, indent);
        }

        // Not named rule(): that would clash with the record's own rule() accessor.
        static Line separator() {
            return new Line("", null, 0, true, null, 0);
        }
    }

    private static final int KEY_ESCAPE = 256;
    private static final int KEY_UP = 265;
    private static final int KEY_DOWN = 264;
    private static final int KEY_BACKSPACE = 259;
    private static final int SCROLLBAR_WIDTH = 3;
    private static final int SCROLLBAR_GUTTER = 8;

    /** How far a reply sits in from the comment it answers. */
    private static final int REPLY_INDENT = 14;
    /** How far a comment's words sit in from its own byline, so the handle reads as a heading. */
    private static final int BODY_INDENT = 8;
    /** The gutter inside a reply's indent where the thread rule is drawn. */
    private static final int THREAD_X = 5;

    /**
     * How many chains to pull in behind the comment list.
     *
     * <p>Replies are one request each, so this stops a hundred-comment post from firing a
     * hundred of them. A thread deeper than this is not one anybody is reading from inside
     * Minecraft, and the untouched ones still say how many replies they are hiding.
     */
    private static final int MAX_REPLY_FETCHES = 12;

    private final String postId;
    private final Panel returnTo;

    private volatile Post post;
    private volatile List<Social.Comment> comments = List.of();
    private final Map<String, List<Social.Comment>> replies = new ConcurrentHashMap<>();
    private final Map<String, Social.Comment> byId = new ConcurrentHashMap<>();
    private volatile String notice = "Loading...";
    private volatile boolean noticeIsError;
    private volatile boolean needsRelayout;
    private boolean requested;

    /** The comment a reply would answer, or null to comment on the post itself. */
    private String selectedId;

    /** Cached because wrapping needs a Canvas, which only exists while drawing. */
    private List<Line> lines = List.of();
    private int wrappedForWidth = -1;
    private int scroll;
    /** Captured while drawing, because a click has to do the same arithmetic without a Canvas. */
    private int lineHeight;

    public PostPanel(String postId, Panel returnTo) {
        this.postId = postId;
        this.returnTo = returnTo;
    }

    @Override
    protected boolean hasSidebar() {
        return false;
    }

    @Override
    protected String subtitle() {
        if (post == null) {
            return "Post";
        }
        return post.author() == null ? "Post" : post.author().displayName() + "'s post";
    }

    @Override
    protected void build() {
        int buttonY = footerTop();

        Control back = add(new Control("Back", () -> navigateTo(returnTo)).primary());
        back.x = contentLeft();
        back.y = buttonY;
        back.width = 70;
        back.height = 18;

        Control close = add(new Control("Close", this::requestClose));
        close.x = left + width - Theme.PAD - 70;
        close.y = buttonY;
        close.width = 70;
        close.height = 18;

        Social.Comment answering = selectedId == null ? null : byId.get(selectedId);
        String who = answering == null || answering.author() == null
                ? null : answering.author().atHandle();
        Control reply = add(new Control(who == null ? "Comment" : "Reply to " + who,
                () -> navigateTo(new CommentPanel(postId, selectedId, who, this, this::markStale))));
        reply.width = 96;
        reply.x = close.x - Theme.GAP - reply.width;
        reply.y = buttonY;
        reply.height = 18;
        // Writing needs the personal token specifically; a clan token can read this thread and
        // not write to it, and a button that only ever explains itself is worse than a grey one.
        ModSession session = ModSession.get();
        reply.enabled = post != null && session != null && session.personal().isPresent();

        if (!requested) {
            requested = true;
            load();
        }
    }

    private void load() {
        ModSession session = ModSession.get();
        Optional<Credential> token = session.personal().or(session::clan);
        if (token.isEmpty()) {
            notice = "No token set up.";
            noticeIsError = true;
            return;
        }
        Credential credential = token.get();

        session.client().post(credential, postId).thenAccept(result -> {
            if (!result.ok()) {
                notice = result.errorMessage();
                noticeIsError = true;
                return;
            }
            post = result.value().orElse(null);
            notice = null;
            invalidateLines();
        }).exceptionally(this::crashed);

        // Comments are a second call; a post with none, or one this token may not read,
        // simply leaves the thread empty rather than failing the screen.
        session.client().postComments(credential, postId, null, 100).thenAccept(result -> {
            if (result.ok()) {
                result.value().ifPresent(page -> {
                    comments = page.items();
                    remember(page.items());
                    loadReplies(session, credential, page.items());
                });
                invalidateLines();
            }
        }).exceptionally(this::crashed);
    }

    /**
     * Pulls in the replies hanging under each top level comment.
     *
     * <p>Without this the screen contradicts itself. A post's comment count includes replies,
     * but the comment list returns only the tops of the chains, so a post saying "3 comments"
     * shows one and reads as broken. Replies are a separate call per chain, which is why only
     * comments that claim to have any are asked about, and only the first {@value
     * #MAX_REPLY_FETCHES} of those.
     */
    private void loadReplies(ModSession session, Credential credential,
                             List<Social.Comment> thread) {
        int asked = 0;
        for (Social.Comment comment : thread) {
            // hasReplies() is a guard, not a hint: asking for the replies to something that
            // has none, or to a reply, is answered with a 400 rather than an empty list.
            if (!comment.hasReplies() || ++asked > MAX_REPLY_FETCHES) {
                continue;
            }
            session.client().commentReplies(credential, comment.id(), null, 100)
                    .thenAccept(result -> {
                        if (result.ok()) {
                            result.value().ifPresent(page -> {
                                replies.put(comment.id(), page.items());
                                remember(page.items());
                            });
                            invalidateLines();
                        }
                    }).exceptionally(this::crashed);
        }
    }

    private void remember(List<Social.Comment> found) {
        for (Social.Comment comment : found) {
            if (comment != null && comment.id() != null) {
                byId.put(comment.id(), comment);
            }
        }
    }

    /**
     * Marks the thread as needing a reload, without touching anything the renderer is using.
     *
     * <p>Called from the network thread when a comment lands, so it only sets a flag. The
     * reload happens in {@link #build()}, which runs when this screen is shown again — by
     * which time the new comment exists and will come back with the rest.
     */
    private void markStale() {
        requested = false;
        selectedId = null;
    }

    private Void crashed(Throwable thrown) {
        notice = "Something went wrong talking to AnarchyHub.";
        noticeIsError = true;
        return null;
    }

    /**
     * Marks both the wrapped text and the controls as out of date.
     *
     * <p>The controls matter as much as the text. Everything here loads after the screen is
     * already open, so {@link #build()} runs while the post is still null — and the Comment
     * button, which is only enabled once there is a post to comment on, was built disabled and
     * never rebuilt. It stayed grey however long you waited and whatever token was set up.
     *
     * <p>Called from network threads, so it only asks; {@link #drawBody} does the rebuilding
     * on the render thread, where changing the control list cannot race the draw reading it.
     */
    private void invalidateLines() {
        wrappedForWidth = -1;
        needsRelayout = true;
    }

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        if (needsRelayout) {
            needsRelayout = false;
            relayout();
        }

        int x = contentLeft();
        int contentWidth = contentWidth();
        int y = contentTop();

        if (post == null) {
            drawPlaceholder(canvas, notice == null ? "Loading..." : notice, null,
                    noticeIsError ? Theme.DANGER : Theme.TEXT_MUTED);
            return;
        }

        List<Line> body = wrappedLines(canvas, contentWidth - SCROLLBAR_GUTTER);
        lineHeight = canvas.lineHeight() + 2;
        int visible = Math.max(1, (contentBottom() - y) / lineHeight);
        boolean overflowing = body.size() > visible;
        scroll = Math.clamp(scroll, 0, Math.max(0, body.size() - visible));

        for (int i = 0; i < visible && i + scroll < body.size(); i++) {
            Line line = body.get(i + scroll);
            int lineY = y + i * lineHeight;
            if (line.commentId() != null && line.commentId().equals(selectedId)) {
                canvas.fill(x - Theme.GAP_TIGHT, lineY - 1,
                        x + contentWidth - SCROLLBAR_GUTTER, lineY + lineHeight - 1,
                        Theme.ROW_SELECTED);
            }
            if (line.rule()) {
                canvas.divider(x, lineY + lineHeight / 2, contentWidth - SCROLLBAR_GUTTER);
                continue;
            }

            // One unbroken rule down the gutter of a whole chain. This is what makes a reply
            // read as hanging off the comment above it; indenting alone did not, because the
            // wrapped lines of a long comment are indented too and looked the same.
            if (line.indent() >= REPLY_INDENT) {
                canvas.fill(x + THREAD_X, lineY - 1, x + THREAD_X + Theme.LINE,
                        lineY + lineHeight - 1, Theme.BORDER);
            }

            int textX = x + line.indent();
            canvas.text(line.text(), textX, lineY, line.colour());
            if (line.trailing() != null) {
                // The age, set after the handle in a quieter colour rather than run into it,
                // so a byline reads as a name with a time beside it and not as one phrase.
                canvas.text(line.trailing(), textX + canvas.textWidth(line.text()) + Theme.GAP,
                        lineY, Theme.TEXT_DIM);
            }
        }

        if (overflowing) {
            int trackX = x + contentWidth - SCROLLBAR_WIDTH;
            int bottom = contentBottom();
            canvas.fill(trackX, y, trackX + SCROLLBAR_WIDTH, bottom, Theme.DIVIDER);
            int trackHeight = bottom - y;
            int thumbHeight = Math.max(14, trackHeight * visible / body.size());
            int thumbY = y + (trackHeight - thumbHeight) * scroll
                    / Math.max(1, body.size() - visible);
            canvas.fill(trackX, thumbY, trackX + SCROLLBAR_WIDTH, thumbY + thumbHeight,
                    Theme.ACCENT);
        }
    }

    /** Builds the flattened line list, re-wrapping only when the width actually changed. */
    private List<Line> wrappedLines(Canvas canvas, int textWidth) {
        if (wrappedForWidth == textWidth) {
            return lines;
        }
        List<Line> built = new ArrayList<>();
        Post current = post;

        if (current.author() != null) {
            built.add(Line.of(current.author().displayName() + "  "
                    + current.author().atHandle(), Theme.TEXT));
        }
        built.add(Line.of(ago(current.createdAt()), Theme.TEXT_DIM));
        built.add(Line.separator());

        for (String line : canvas.wrap(clean(current.content()), textWidth)) {
            built.add(Line.of(line, Theme.TEXT));
        }

        if (current.hasImage()) {
            // Named rather than drawn, and the reason is not laziness. Every upload is
            // converted to WebP, and Minecraft decodes images with stb, which does not read
            // WebP at all — there is nothing here the game could be handed to draw. Saying
            // the post has a picture and where it lives beats pretending it has none.
            built.add(Line.separator());
            built.add(Line.of("Image attached", Theme.TEXT_MUTED));
            for (String line : canvas.wrap(imageAddress(current.imageUrl()), textWidth)) {
                built.add(Line.of(line, Theme.TEXT_DIM));
            }
        }

        built.add(Line.separator());
        List<String> counts = new ArrayList<>();
        if (current.reactionCount() >= 0) {
            counts.add(current.reactionCount() + " reaction"
                    + (current.reactionCount() == 1 ? "" : "s"));
        }
        if (current.commentCount() >= 0) {
            counts.add(current.commentCount() + " comment"
                    + (current.commentCount() == 1 ? "" : "s"));
        }
        if (!counts.isEmpty()) {
            built.add(Line.of(String.join("   ", counts), Theme.TEXT_MUTED));
        }

        List<Social.Comment> thread = comments;
        if (!thread.isEmpty()) {
            built.add(Line.separator());
            built.add(Line.of("Comments", Theme.TEXT_MUTED));
            boolean first = true;
            for (Social.Comment comment : thread) {
                // A blank line between comments; without it the thread reads as one block.
                if (!first) {
                    built.add(Line.of("", Theme.TEXT));
                }
                first = false;
                appendComment(canvas, built, comment, textWidth, 0);

                List<Social.Comment> chain = replies.get(comment.id());
                if (chain != null) {
                    for (Social.Comment reply : chain) {
                        appendComment(canvas, built, reply, textWidth, REPLY_INDENT);
                    }
                } else if (comment.hasReplies()) {
                    // Still loading, or past the fetch limit. Saying how many are hidden beats
                    // a thread that silently disagrees with the count printed above it.
                    built.add(Line.inChain(comment.replyCount() + " repl"
                            + (comment.replyCount() == 1 ? "y" : "ies"),
                            Theme.TEXT_DIM, REPLY_INDENT));
                }
            }
        }

        lines = built;
        wrappedForWidth = textWidth;
        return built;
    }

    /** One comment's heading and body, indented, every line tagged with the comment it is. */
    private void appendComment(Canvas canvas, List<Line> built, Social.Comment comment,
                               int textWidth, int indent) {
        String who = comment.author() == null ? "someone" : comment.author().atHandle();
        built.add(Line.byline(who, ago(comment.createdAt()), comment.id(), indent));

        int bodyIndent = indent + BODY_INDENT;
        int room = Math.max(40, textWidth - bodyIndent);
        String body = comment.deleted() ? "(deleted)" : clean(comment.content());
        for (String line : canvas.wrap(body, room)) {
            built.add(Line.ofComment(line, comment.deleted() ? Theme.TEXT_DIM : Theme.TEXT,
                    comment.id(), bodyIndent));
        }
        if (comment.hasImage()) {
            for (String line : canvas.wrap("Image: " + imageAddress(comment.imageUrl()), room)) {
                built.add(Line.ofComment(line, Theme.TEXT_DIM, comment.id(), bodyIndent));
            }
        }
    }

    /**
     * An attachment's address, as something a person can put in a browser.
     *
     * <p>An attachment is either a path this platform hosts or a link to somewhere else, and
     * the API tells the two apart by exactly that spelling, so only the relative one gets the
     * site in front of it.
     *
     * <p>It is shown and never followed. {@code imageUrl} may name any host on the internet
     * and is written by whoever wrote the post, so a mod that fetched it automatically would
     * be one that fetches whatever a stranger points it at.
     */
    private static String imageAddress(String imageUrl) {
        return imageUrl.startsWith("/") ? ModSession.SITE_URL + imageUrl : imageUrl;
    }

    /**
     * Selects the comment under the pointer, so the footer button knows what it is answering.
     *
     * <p>Controls get first refusal, because the buttons sit over the same panel. Clicking the
     * selected comment again clears it, which is how somebody backs out of replying to a
     * particular person without leaving the screen.
     */
    @Override
    public boolean mouseClicked(int mouseX, int mouseY) {
        if (super.mouseClicked(mouseX, mouseY)) {
            return true;
        }
        String clicked = commentAt(mouseX, mouseY);
        if (clicked == null) {
            return false;
        }
        selectedId = clicked.equals(selectedId) ? null : clicked;
        relayout();
        return true;
    }

    /** Which comment the pointer is over, repeating the arithmetic {@link #drawBody} used. */
    private String commentAt(int mouseX, int mouseY) {
        int x = contentLeft();
        if (lineHeight <= 0 || lines.isEmpty()
                || mouseX < x || mouseX > x + contentWidth()
                || mouseY < contentTop() || mouseY >= contentBottom()) {
            return null;
        }
        int index = (mouseY - contentTop()) / lineHeight + scroll;
        return index >= 0 && index < lines.size() ? lines.get(index).commentId() : null;
    }

    @Override
    public boolean mouseScrolled(double amount) {
        if (lines.isEmpty()) {
            return false;
        }
        scroll = Math.max(0, scroll - (int) Math.signum(amount) * 3);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode) {
        switch (keyCode) {
            case KEY_ESCAPE, KEY_BACKSPACE -> {
                navigateTo(returnTo);
                return true;
            }
            case KEY_UP -> {
                scroll = Math.max(0, scroll - 1);
                return true;
            }
            case KEY_DOWN -> {
                scroll = Math.min(Math.max(0, lines.size() - 1), scroll + 1);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Strips the control characters the Minecraft font would draw as boxes, and collapses runs
     * of spaces — but keeps line breaks, which {@link Canvas#wrap} now lays out properly.
     *
     * <p>Flattening them was right when nothing could render a break. It stopped being right
     * the moment posts could be written with paragraphs, because a post read here would no
     * longer look like the post that was written.
     */
    private static String clean(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        boolean lastWasSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r') {
                continue;
            }
            if (c == '\n') {
                out.append('\n');
                // So a space sitting just after a break is dropped rather than indenting it.
                lastWasSpace = true;
                continue;
            }
            if (Character.isISOControl(c) || c == ' ' || c == '\t') {
                if (!lastWasSpace && !out.isEmpty()) {
                    out.append(' ');
                    lastWasSpace = true;
                }
                continue;
            }
            out.append(c);
            lastWasSpace = false;
        }
        return out.toString().trim();
    }

    private static String ago(Instant when) {
        if (when == null) {
            return "";
        }
        Duration since = Duration.between(when, Instant.now());
        long minutes = since.toMinutes();
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 60) {
            return minutes + "m ago";
        }
        long hours = since.toHours();
        return hours < 24 ? hours + "h ago" : since.toDays() + "d ago";
    }
}
