package org.anarchyhub.connect.ui;

import org.anarchyhub.connect.ModSession;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.http.ApiResult;
import org.anarchyhub.connect.core.http.RateLimitInfo;
import org.anarchyhub.connect.core.model.ClanData;
import org.anarchyhub.connect.core.model.Directory;
import org.anarchyhub.connect.core.model.Page;
import org.anarchyhub.connect.core.model.User;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * The main screen: a section list on the left, the selected section's rows on the right.
 *
 * <p>Sections load on demand rather than up front. Opening the dashboard costs one request
 * for the account, and each section costs one more the first time it is visited — which keeps
 * casual use far below the 300 per minute the API allows.
 */
public final class DashboardPanel extends Panel {

    /** What the header needs, so the dashboard never reaches into a service to draw itself. */
    public record State(User account, RateLimitInfo rateLimit, int unreadNotifications,
                        boolean connected, String problem) {

        public static State disconnected() {
            return new State(null, RateLimitInfo.UNKNOWN, 0, false, null);
        }
    }

    /**
     * One line of a section. Three text slots is enough for every list this mod shows.
     *
     * <p>{@code postId} is set when the row leads somewhere; those rows highlight on hover and
     * open the post. Rows without one are not clickable and deliberately give no hover
     * feedback, so the interface never suggests an action it does not have.
     */
    private record Row(String primary, String secondary, String trailing, int trailingColour,
                       String postId) {

        Row(String primary, String secondary) {
            this(primary, secondary, "", Theme.TEXT_MUTED, null);
        }

        Row(String primary, String secondary, String trailing, int trailingColour) {
            this(primary, secondary, trailing, trailingColour, null);
        }

        Row linkedTo(String id) {
            return new Row(primary, secondary, trailing, trailingColour, id);
        }

        boolean clickable() {
            return postId != null && !postId.isEmpty();
        }
    }

    private enum Section {
        FEED("Feed"),
        NOTIFICATIONS("Notifications"),
        PROFILE("My profile"),
        CLANS("My clans"),
        CLAN("Clan"),
        SEARCH("Search"),
        LEADERBOARD("Leaderboard");

        final String label;

        Section(String label) {
            this.label = label;
        }
    }

    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_ENTER = 257;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_UP = 265;
    private static final int KEY_DOWN = 264;

    private final State state;
    private Section current = Section.FEED;

    // Written from API callback threads, read while drawing.
    private volatile List<Row> rows = List.of();
    private volatile String notice = "Loading...";
    private volatile boolean noticeIsError;
    private volatile Section loadedFor;

    private final StringBuilder searchText = new StringBuilder();
    private int scroll;

    // List geometry, recorded while drawing and read when a click arrives.
    private int listX;
    private int listTop;
    private int listRowHeight;
    private int listVisible;
    private int listWidth;
    private int hoverX = -1;
    private int hoverY = -1;

    public DashboardPanel(State state) {
        this.state = state;
    }

    @Override
    protected String subtitle() {
        if (!state.connected()) {
            return "Not connected";
        }
        // Read live rather than from the snapshot: the account refresh is in flight while this
        // screen opens, so a frozen copy would say "Connected" forever.
        User account = currentAccount();
        return account == null ? "Connected"
                : account.displayName() + "  " + account.atHandle();
    }

    private User currentAccount() {
        User live = ModSession.get() == null ? null : ModSession.get().account();
        return live != null ? live : state.account();
    }

    @Override
    protected void build() {
        int y = top + Theme.HEADER_HEIGHT + Theme.GAP;
        for (Section section : Section.values()) {
            Control item = add(new Control(section.label, () -> select(section)));
            item.x = left;
            item.y = y;
            item.width = Theme.SIDEBAR_WIDTH - Theme.LINE;
            item.height = Theme.NAV_ITEM_HEIGHT;
            item.active = section == current;
            item.enabled = state.connected();
            y += Theme.NAV_ITEM_HEIGHT;
        }

        // Not a Section: it opens its own screen rather than swapping the list beside the
        // sidebar, and it is the one entry that must work with no token at all — it is where
        // a token is put in, so it cannot be gated behind having one.
        Control settings = add(new Control("Settings",
                () -> navigateTo(new SettingsPanel(this))));
        settings.x = left;
        settings.y = y;
        settings.width = Theme.SIDEBAR_WIDTH - Theme.LINE;
        settings.height = Theme.NAV_ITEM_HEIGHT;

        int buttonWidth = 76;
        int buttonHeight = 18;
        int buttonY = footerTop();

        Control close = add(new Control("Close", this::requestClose));
        close.x = left + width - Theme.PAD - buttonWidth;
        close.y = buttonY;
        close.width = buttonWidth;
        close.height = buttonHeight;

        Control primary = add(new Control(state.connected() ? "Refresh" : "Set up token",
                this::refreshOrSetUp).primary());
        primary.x = close.x - Theme.GAP - buttonWidth;
        primary.y = buttonY;
        primary.width = buttonWidth;
        primary.height = buttonHeight;

        if (state.connected()) {
            Control compose = add(new Control("New post",
                    () -> navigateTo(new ComposePanel(this))));
            compose.x = primary.x - Theme.GAP - buttonWidth;
            compose.y = buttonY;
            compose.width = buttonWidth;
            compose.height = buttonHeight;
        }

        if (state.connected() && loadedFor != current) {
            load(current);
        }
    }

    private void select(Section section) {
        if (section == current) {
            return;
        }
        current = section;
        scroll = 0;
        rows = List.of();
        notice = null;
        // Rebuild so the sidebar highlight follows the selection.
        relayout();
    }

    private void refreshOrSetUp() {
        if (!state.connected()) {
            navigateTo(new SetupPanel());
            return;
        }
        ModSession.get().refreshAccount();
        loadedFor = null;
        scroll = 0;
        relayout();
    }

    // ---- loading ---------------------------------------------------------------

    private void load(Section section) {
        ModSession session = ModSession.get();
        Optional<Credential> personal = session.personal();
        if (personal.isEmpty()) {
            return;
        }
        loadedFor = section;
        notice = "Loading...";
        noticeIsError = false;
        Credential token = personal.get();

        switch (section) {
            case FEED -> collect(session.client().feed(token, null, 50),
                    page -> page.items().stream().map(post -> new Row(
                            clean(post.content()),
                            (post.author() == null ? "" : post.author().atHandle() + "  ")
                                    + ago(post.createdAt())).linkedTo(post.id())).toList(),
                    "Your feed is empty.");

            case NOTIFICATIONS -> collect(session.client().notifications(token, null, 50, false),
                    page -> page.items().stream().map(n -> new Row(
                            n.describe(),
                            ago(n.createdAt()),
                            n.read() ? "" : "unread",
                            n.read() ? Theme.TEXT_DIM : Theme.ACCENT)
                            // payload.postId first; the href is a slug link, not an id.
                            .linkedTo(n.postId() != null ? n.postId() : postIdFrom(n.href()))).toList(),
                    "No notifications.");

            case CLANS -> collect(session.client().myClans(token, null, 50, false),
                    page -> page.items().stream().map(m -> new Row(
                            m.clan() == null ? "Unknown clan" : m.clan().displayName(),
                            "joined " + ago(m.joinedAt()),
                            m.role().label(),
                            Theme.rankColour(m.role().name()))).toList(),
                    "You are not in any clans.");

            case LEADERBOARD -> collect(session.client().leaderboard(token, 25),
                    page -> page.items().stream().map(e -> new Row(
                            "#" + e.rank() + "  " + (e.user() == null ? "?"
                                    : e.user().displayName()),
                            e.user() == null ? "" : e.user().atHandle(),
                            String.valueOf(e.score()),
                            Theme.ACCENT)).toList(),
                    "The leaderboard is empty.");

            case PROFILE -> loadProfile(session, token);
            case CLAN -> loadClan(session);
            case SEARCH -> {
                notice = searchText.isEmpty() ? "Type to search players and clans." : null;
                if (!searchText.isEmpty()) {
                    runSearch();
                }
            }
        }
    }

    /** Shared completion handling for the paged sections. */
    private <T> void collect(CompletableFuture<ApiResult<Page<T>>> call,
                             java.util.function.Function<Page<T>, List<Row>> mapper,
                             String emptyMessage) {
        call.thenAccept(result -> {
            if (!result.ok()) {
                fail(result.errorMessage());
                return;
            }
            List<Row> mapped = result.value().map(mapper).orElse(List.of());
            rows = mapped;
            notice = mapped.isEmpty() ? emptyMessage : null;
            noticeIsError = false;
        }).exceptionally(this::crashed);
    }

    private void loadProfile(ModSession session, Credential token) {
        session.client().myReputation(token).thenAccept(result -> {
            List<Row> built = new ArrayList<>();
            User account = currentAccount();
            if (account != null) {
                built.add(new Row(account.displayName(), account.atHandle()));
                built.add(new Row("Minecraft",
                        account.hasVerifiedMinecraftName() ? account.mcUsername() : "not verified",
                        account.hasVerifiedMinecraftName() ? "verified" : "",
                        account.hasVerifiedMinecraftName() ? Theme.SUCCESS : Theme.TEXT_DIM));
                if (account.bio() != null && !account.bio().isBlank()) {
                    built.add(new Row(clean(account.bio()), "bio"));
                }
                if (!account.skills().isEmpty()) {
                    built.add(new Row(String.join(", ", account.skills()), "skills"));
                }
            }
            if (result.ok()) {
                Directory.Reputation reputation = result.value()
                        .orElse(new Directory.Reputation(0, 0, -1));
                built.add(new Row("Reputation", reputation.vouches() + " vouches",
                        String.valueOf(reputation.score()), Theme.ACCENT));
                if (reputation.knowsFlagged() && reputation.flagged() > 0) {
                    // Only ever visible to the person it is about.
                    built.add(new Row("Held by moderation", "not counted in your score",
                            String.valueOf(reputation.flagged()), Theme.WARNING));
                }
            }
            rows = built;
            notice = built.isEmpty() ? "Nothing to show yet." : null;
            noticeIsError = false;
        }).exceptionally(this::crashed);
    }

    private void loadClan(ModSession session) {
        Optional<Credential> clanToken = session.clan();
        if (clanToken.isEmpty()) {
            rows = List.of();
            notice = "No clan token set up. Add one to see your clan.";
            noticeIsError = false;
            return;
        }
        Credential token = clanToken.get();
        session.client().clan(token).thenAccept(result -> {
            if (!result.ok()) {
                fail(result.errorMessage());
                return;
            }
            List<Row> built = new ArrayList<>();
            result.value().ifPresent(clan -> {
                built.add(new Row(clan.displayName(), clan.bracketedTag()));
                if (clan.hasLevel()) {
                    built.add(new Row("Level", "", String.valueOf(clan.level()), Theme.ACCENT));
                }
                if (clan.hasMemberCount()) {
                    built.add(new Row("Members", "", String.valueOf(clan.memberCount()),
                            Theme.TEXT));
                }
            });
            rows = built;
            notice = built.isEmpty() ? "Nothing to show." : null;
            loadRoster(session, token, built);
        }).exceptionally(this::crashed);
    }

    /** Appends the roster when the token's rank allows it; a 403 here is normal, not an error. */
    private void loadRoster(ModSession session, Credential token, List<Row> existing) {
        session.client().clanMembers(token, null, 50, false).thenAccept(result -> {
            if (!result.ok()) {
                return;
            }
            List<Row> built = new ArrayList<>(existing);
            result.value().ifPresent(page -> {
                for (ClanData.Membership member : page.items()) {
                    built.add(new Row(
                            member.user() == null ? "Unknown" : member.user().displayName(),
                            member.user() == null ? "" : member.user().atHandle(),
                            member.role().label(),
                            Theme.rankColour(member.role().name())));
                }
            });
            rows = built;
        });
    }

    private void runSearch() {
        ModSession session = ModSession.get();
        session.personal().ifPresent(token -> {
            String query = searchText.toString();
            notice = "Searching...";
            session.client().search(token, query, null).thenAccept(result -> {
                if (!result.ok()) {
                    fail(result.errorMessage());
                    return;
                }
                List<Row> built = new ArrayList<>();
                result.value().ifPresent(found -> {
                    found.players().forEach(p ->
                            built.add(new Row(p.displayName(), p.atHandle(), "player",
                                    Theme.TEXT_DIM)));
                    found.clans().forEach(c ->
                            built.add(new Row(c.displayName(), c.bracketedTag(), "clan",
                                    Theme.TEXT_DIM)));
                });
                rows = built;
                notice = built.isEmpty() ? "Nothing found for \"" + query + "\"." : null;
                noticeIsError = false;
            }).exceptionally(this::crashed);
        });
    }

    private void fail(String message) {
        rows = List.of();
        notice = message;
        noticeIsError = true;
    }

    private Void crashed(Throwable thrown) {
        fail("Something went wrong talking to AnarchyHub.");
        return null;
    }

    // ---- drawing ---------------------------------------------------------------

    @Override
    protected void drawBody(Canvas canvas, int mouseX, int mouseY) {
        hoverX = mouseX;
        hoverY = mouseY;
        int x = contentLeft();
        int contentWidth = contentWidth();
        int y = contentTop();

        if (!state.connected()) {
            drawPlaceholder(canvas, "No token set up yet",
                    state.problem() == null
                            ? "Choose Set up token to connect your account."
                            : state.problem(),
                    state.problem() == null ? Theme.TEXT_MUTED : Theme.DANGER);
            return;
        }

        canvas.text(current.label, x, y, Theme.TEXT);

        // Row count sits beside the heading, where nothing else competes for the space.
        int headingRight = x + canvas.textWidth(current.label);
        int loaded = rows.size();
        if (loaded > 0) {
            String count = String.valueOf(loaded);
            canvas.text(count, headingRight + Theme.GAP, y, Theme.TEXT_DIM);
            headingRight += Theme.GAP + canvas.textWidth(count);
        }
        drawQuota(canvas, x, y, contentWidth, headingRight);
        y += canvas.lineHeight() + Theme.GAP_TIGHT;
        canvas.divider(x, y, contentWidth);
        y += Theme.GAP;

        if (current == Section.SEARCH) {
            canvas.rect(x, y, contentWidth, 18, Theme.PANEL_RAISED);
            canvas.fill(x, y + 17, x + contentWidth, y + 18,
                    searchText.isEmpty() ? Theme.BORDER : Theme.ACCENT);
            String shown = searchText.isEmpty() ? "Type a name, then press Enter"
                    : searchText.toString();
            canvas.text(canvas.truncate(shown, contentWidth - Theme.GAP * 2), x + Theme.GAP,
                    y + 5, searchText.isEmpty() ? Theme.TEXT_DIM : Theme.TEXT);
            y += 18 + Theme.GAP;
        }

        String message = notice;
        List<Row> current = rows;
        if (current.isEmpty()) {
            drawPlaceholder(canvas, message == null ? "Nothing here" : message, null,
                    noticeIsError ? Theme.DANGER : Theme.TEXT_MUTED);
            return;
        }

        drawRows(canvas, current, x, y, contentWidth);
    }

    /** Scrollbar gutter along the right edge of the list. */
    private static final int SCROLLBAR_WIDTH = 3;
    private static final int SCROLLBAR_GUTTER = 8;

    private void drawRows(Canvas canvas, List<Row> list, int x, int y, int contentWidth) {
        int bottom = contentBottom();
        int rowHeight = Theme.ROW_HEIGHT;

        // Fill the whole available height. This previously carried a fudge factor that threw
        // away most of two rows, which is why a short list looked half empty.
        int visible = Math.max(1, (bottom - y) / rowHeight);
        boolean overflowing = list.size() > visible;
        scroll = Math.clamp(scroll, 0, Math.max(0, list.size() - visible));

        // Text stops short of the scrollbar rather than running underneath it.
        int textWidth = contentWidth - (overflowing ? SCROLLBAR_GUTTER : 0);

        // Remembered for hit testing, which happens on a later call than drawing.
        listX = x;
        listTop = y;
        listRowHeight = rowHeight;
        listVisible = visible;
        listWidth = textWidth;

        for (int i = 0; i < visible && i + scroll < list.size(); i++) {
            Row row = list.get(i + scroll);
            int rowY = y + i * rowHeight;

            boolean hovered = row.clickable()
                    && mouseWithinRow(hoverX, hoverY, rowY, rowHeight, textWidth, x);
            if (hovered) {
                canvas.fill(x - Theme.GAP_TIGHT, rowY - 1, x + textWidth,
                        rowY + rowHeight - 3, Theme.ROW_HOVER);
                canvas.fill(x - Theme.GAP_TIGHT, rowY - 1, x - Theme.GAP_TIGHT + 2,
                        rowY + rowHeight - 3, Theme.ACCENT);
            }

            int trailingWidth = row.trailing().isEmpty() ? 0
                    : canvas.textWidth(row.trailing()) + Theme.GAP;
            int textRoom = textWidth - trailingWidth;

            canvas.text(canvas.truncate(row.primary(), textRoom), x, rowY + 3, Theme.TEXT);
            if (!row.secondary().isEmpty()) {
                canvas.text(canvas.truncate(row.secondary(), textRoom), x, rowY + 14,
                        Theme.TEXT_DIM);
            }
            if (!row.trailing().isEmpty()) {
                canvas.textRight(row.trailing(), x + textWidth, rowY + 3, row.trailingColour());
            }
            if (i + scroll < list.size() - 1 && i < visible - 1) {
                canvas.divider(x, rowY + rowHeight - 2, textWidth);
            }
        }

        if (overflowing) {
            drawScrollbar(canvas, x + contentWidth - SCROLLBAR_WIDTH, y, bottom,
                    list.size(), visible);
        }
    }

    /**
     * A slim position indicator instead of a line of counter text.
     *
     * <p>It says the same thing in a fraction of the space, and cannot collide with the
     * buttons the way the old label did.
     */
    private void drawScrollbar(Canvas canvas, int x, int top, int bottom, int total, int visible) {
        int trackHeight = bottom - top;
        canvas.fill(x, top, x + SCROLLBAR_WIDTH, bottom, Theme.DIVIDER);

        int thumbHeight = Math.max(14, trackHeight * visible / total);
        int scrollRange = Math.max(1, total - visible);
        int thumbY = top + (trackHeight - thumbHeight) * scroll / scrollRange;
        canvas.fill(x, thumbY, x + SCROLLBAR_WIDTH, thumbY + thumbHeight, Theme.ACCENT);
    }

    /**
     * The API budget, right aligned on the heading row, with a word for what it counts.
     *
     * <p>Two numbers on their own read as a score somebody is keeping. They are the requests
     * this token has left out of the 300 it gets, and the allowance refills on its own, so
     * naming them is the difference between a glance and a worry.
     *
     * <p>The longest label that fits without reaching the heading is the one drawn, and none
     * is drawn if none fits — a label that overlaps the section name is worse than no label.
     */
    private void drawQuota(Canvas canvas, int x, int y, int contentWidth, int headingRight) {
        RateLimitInfo limit = ModSession.get().client().transport().lastRateLimit();
        if (!limit.known()) {
            return;
        }
        String counts = limit.remaining() + " / " + limit.limit();
        int right = x + contentWidth;
        canvas.textRight(counts, right, y, Theme.quotaColour(limit.fractionRemaining()));

        int labelRight = right - canvas.textWidth(counts) - Theme.GAP;
        // "this minute" only where the window really is a minute; the API reports the length
        // rather than promising it, and a label that quietly lies is worse than a vague one.
        String[] labels = limit.windowSeconds() == 60
                ? new String[] {"API requests left this minute", "API requests left", "left"}
                : new String[] {"API requests left", "left"};
        for (String label : labels) {
            if (labelRight - canvas.textWidth(label) > headingRight + Theme.GAP_WIDE) {
                canvas.textRight(label, labelRight, y, Theme.TEXT_DIM);
                return;
            }
        }
    }

    // ---- input -----------------------------------------------------------------

    private boolean mouseWithinRow(int mouseX, int mouseY, int rowY, int rowHeight,
                                   int rowWidth, int rowX) {
        return mouseX >= rowX - Theme.GAP_TIGHT && mouseX < rowX + rowWidth
                && mouseY >= rowY - 1 && mouseY < rowY + rowHeight - 3;
    }

    @Override
    public boolean mouseClicked(int mouseX, int mouseY) {
        // Buttons and the sidebar get first refusal; they overlap nothing, but they are the
        // controls the player is most likely aiming at.
        if (super.mouseClicked(mouseX, mouseY)) {
            return true;
        }
        if (listRowHeight <= 0) {
            return false;
        }
        List<Row> list = rows;
        for (int i = 0; i < listVisible && i + scroll < list.size(); i++) {
            Row row = list.get(i + scroll);
            if (!row.clickable()) {
                continue;
            }
            int rowY = listTop + i * listRowHeight;
            if (mouseWithinRow(mouseX, mouseY, rowY, listRowHeight, listWidth, listX)) {
                navigateTo(new PostPanel(row.postId(), this));
                return true;
            }
        }
        return false;
    }

    /**
     * Last-resort post id from a notification's href.
     *
     * <p>Only used when the payload carried no {@code postId}. The href is a display link
     * built from the post's slug and short id, so what it yields is often not an id at all —
     * which is why the payload is preferred and this is the fallback.
     */
    private static String postIdFrom(String href) {
        if (href == null || !href.startsWith("/posts/")) {
            return null;
        }
        String tail = href.substring("/posts/".length());
        for (String terminator : new String[]{"/", "#", "?"}) {
            int cut = tail.indexOf(terminator);
            if (cut >= 0) {
                tail = tail.substring(0, cut);
            }
        }
        return tail.isEmpty() ? null : tail;
    }

    @Override
    public boolean mouseScrolled(double amount) {
        if (rows.isEmpty()) {
            return false;
        }
        // Three rows a notch; one felt sluggish on a long roster. Clamped when drawing,
        // which is the only place the visible count is known.
        scroll = Math.max(0, scroll - (int) Math.signum(amount) * 3);
        return true;
    }

    @Override
    public boolean charTyped(char typedChar) {
        if (current != Section.SEARCH || typedChar < ' ') {
            return false;
        }
        searchText.append(typedChar);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode) {
        if (keyCode == KEY_ESCAPE) {
            requestClose();
            return true;
        }
        // Arrow keys rather than the wheel: scrolling arrives through a different Minecraft
        // method on each version, and these already reach here on both.
        if (keyCode == KEY_UP) {
            scroll = Math.max(0, scroll - 1);
            return true;
        }
        if (keyCode == KEY_DOWN) {
            scroll = Math.min(Math.max(0, rows.size() - 1), scroll + 1);
            return true;
        }
        if (current != Section.SEARCH) {
            return false;
        }
        if (keyCode == KEY_BACKSPACE && !searchText.isEmpty()) {
            searchText.deleteCharAt(searchText.length() - 1);
            return true;
        }
        if (keyCode == KEY_ENTER && !searchText.isEmpty()) {
            runSearch();
            return true;
        }
        return false;
    }

    @Override
    public boolean pasteText(String text) {
        if (current != Section.SEARCH || text == null || text.isBlank()) {
            return false;
        }
        searchText.append(text.trim());
        return true;
    }

    /**
     * Flattens post text to a single line.
     *
     * <p>Posts are written in a web textarea and routinely contain newlines and tabs. The
     * Minecraft font has no glyph for those, so it draws a placeholder box — the stray marks
     * mid-sentence in a feed. Collapsing them to spaces is what the row layout wants anyway,
     * since each row is one line.
     */
    private static String clean(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        boolean lastWasSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            boolean blank = c == '\n' || c == '\r' || c == '\t' || c == ' ';
            if (Character.isISOControl(c) || blank) {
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
        if (hours < 24) {
            return hours + "h ago";
        }
        return since.toDays() + "d ago";
    }
}
