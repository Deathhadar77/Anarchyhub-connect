package org.anarchyhub.connect.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * A screen's chrome, layout, hit testing and painting — all of it, with no Minecraft types.
 *
 * <p>Everything a screen actually does lives here or in a subclass. The per-version classes
 * that own a {@code Panel} do nothing but forward events in and supply a {@link Canvas}, which
 * is what keeps one implementation serving both sides of the 26.1 rendering rewrite.
 *
 * <p>Controls are drawn and hit-tested here rather than using vanilla widgets. That is not
 * reinvention for its own sake: the widget constructors moved in the same release the render
 * pipeline did, and a flat rectangle with a label needs none of what they provide.
 */
public abstract class Panel {

    /** A clickable region. Flat, no bevel: state is shown with colour, not with relief. */
    public static final class Control {
        public final String label;
        public final Runnable action;
        public int x;
        public int y;
        public int width;
        public int height;
        public boolean enabled = true;
        public boolean primary;
        /** Set when the control names where you already are, so it reads as current. */
        public boolean active;

        public Control(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }

        public Control primary() {
            this.primary = true;
            return this;
        }

        public boolean contains(int mouseX, int mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    protected int screenWidth;
    protected int screenHeight;
    protected int left;
    protected int top;
    protected int width;
    protected int height;

    protected final List<Control> controls = new ArrayList<>();

    /** Set by the host when a screen change is requested, so navigation stays version-neutral. */
    private Panel requestedPanel;
    private boolean closeRequested;

    /** Recomputes geometry for the current window and rebuilds controls. */
    public final void layout(int screenWidth, int screenHeight) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.width = Math.min(Theme.MAX_PANEL_WIDTH, screenWidth - Theme.PAD * 2);
        this.height = Math.min(Theme.MAX_PANEL_HEIGHT, screenHeight - Theme.PAD * 2);
        this.left = (screenWidth - width) / 2;
        this.top = (screenHeight - height) / 2;
        controls.clear();
        build();
    }

    /** Registers controls once geometry is known. */
    protected abstract void build();

    /**
     * Rebuilds the controls in place.
     *
     * <p>Needed after anything that changes what a control should look like, because the
     * flags {@link #build()} sets — active, enabled, label — are captured once and would
     * otherwise stay stale while the body drew the new state.
     */
    protected void relayout() {
        layout(screenWidth, screenHeight);
    }

    /** Second line of the header. */
    protected abstract String subtitle();

    /** Painted between the chrome and the controls. */
    protected abstract void drawBody(Canvas canvas, int mouseX, int mouseY);

    protected boolean hasSidebar() {
        return true;
    }

    // ---- geometry --------------------------------------------------------------

    protected int contentLeft() {
        return left + (hasSidebar() ? Theme.SIDEBAR_WIDTH : 0) + Theme.PAD;
    }

    protected int contentTop() {
        return top + Theme.HEADER_HEIGHT + Theme.PAD;
    }

    protected int contentWidth() {
        return width - (hasSidebar() ? Theme.SIDEBAR_WIDTH : 0) - Theme.PAD * 2;
    }

    /**
     * Bottom of the scrollable area.
     *
     * <p>Stops above the footer strip so list rows and the buttons cannot overlap. They share
     * the panel, and whichever draws last would otherwise sit on top of the other.
     */
    protected int contentBottom() {
        return top + height - Theme.PAD - Theme.FOOTER_HEIGHT;
    }

    /** Top edge of the reserved footer strip, where action buttons are placed. */
    protected int footerTop() {
        return top + height - Theme.PAD - Theme.FOOTER_HEIGHT + Theme.GAP;
    }

    protected Control add(Control control) {
        controls.add(control);
        return control;
    }

    // ---- painting --------------------------------------------------------------

    public final void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.fill(0, 0, screenWidth, screenHeight, Theme.SCRIM);
        canvas.rect(left, top, width, height, Theme.PANEL);
        canvas.outline(left, top, width, height, Theme.BORDER);

        drawHeader(canvas);
        if (hasSidebar()) {
            int right = left + Theme.SIDEBAR_WIDTH;
            canvas.fill(left, top + Theme.HEADER_HEIGHT, right, top + height, Theme.PANEL_RAISED);
            canvas.fill(right - Theme.LINE, top + Theme.HEADER_HEIGHT, right, top + height,
                    Theme.DIVIDER);
        }

        drawBody(canvas, mouseX, mouseY);

        // Rule separating the footer from the content it must never overlap.
        int contentX = contentLeft();
        canvas.divider(contentX, contentBottom() + Theme.GAP_TIGHT, contentWidth());

        for (Control control : controls) {
            drawControl(canvas, control, mouseX, mouseY);
        }
    }

    private void drawHeader(Canvas canvas) {
        int headerBottom = top + Theme.HEADER_HEIGHT;
        canvas.fill(left, top, left + width, headerBottom, Theme.PANEL_RAISED);
        canvas.fill(left, headerBottom - Theme.LINE, left + width, headerBottom, Theme.DIVIDER);

        // The mark sits on the same 12px inset as the text beside it, which leaves an equal
        // 12px under it in a 44px header without any number here having to say so.
        canvas.logo(left + Theme.PAD, top + Theme.GAP_WIDE, Theme.LOGO_SIZE);

        int textLeft = left + Theme.PAD + Theme.LOGO_SIZE + Theme.GAP;
        canvas.text("AnarchyHub", textLeft, top + Theme.GAP_WIDE, Theme.TEXT);
        canvas.text(canvas.truncate(subtitle(), width - Theme.PAD * 4),
                textLeft, top + Theme.GAP_WIDE + 11, Theme.TEXT_DIM);
    }

    /**
     * Draws one control. Sidebar entries read as list rows and actions read as buttons, which
     * is the difference between navigating and committing to something.
     */
    private void drawControl(Canvas canvas, Control control, int mouseX, int mouseY) {
        boolean hovered = control.enabled && control.contains(mouseX, mouseY);
        boolean sidebarItem = control.x < left + Theme.SIDEBAR_WIDTH && hasSidebar();

        int background;
        int foreground;
        if (!control.enabled) {
            background = Theme.PANEL_RAISED;
            foreground = Theme.TEXT_DIM;
        } else if (control.primary) {
            background = hovered ? Theme.mix(Theme.ACCENT, 0xFFFFFFFF, 0.15f) : Theme.ACCENT;
            foreground = Theme.TEXT_ON_ACCENT;
        } else if (control.active) {
            background = Theme.ROW_SELECTED;
            foreground = Theme.TEXT;
        } else if (hovered) {
            background = Theme.ROW_HOVER;
            foreground = Theme.TEXT;
        } else {
            background = sidebarItem ? 0x00000000 : Theme.PANEL_RAISED;
            foreground = Theme.TEXT_MUTED;
        }

        if ((background >>> 24) != 0) {
            canvas.rect(control.x, control.y, control.width, control.height, background);
        }
        if (control.active && sidebarItem) {
            // The accent marks the current place, and only ever the current place.
            canvas.rect(control.x, control.y, 2, control.height, Theme.ACCENT);
        }
        if (!control.primary && !sidebarItem && control.enabled) {
            canvas.outline(control.x, control.y, control.width, control.height, Theme.BORDER);
        }

        int textY = control.y + (control.height - canvas.lineHeight()) / 2 + 1;
        if (sidebarItem) {
            canvas.text(canvas.truncate(control.label, control.width - Theme.GAP_WIDE * 2),
                    control.x + Theme.GAP_WIDE, textY, foreground);
        } else {
            canvas.textCentred(canvas.truncate(control.label, control.width - Theme.GAP),
                    control.x + control.width / 2, textY, foreground);
        }
    }

    /** A headline and optional detail, centred in the content area. */
    protected void drawPlaceholder(Canvas canvas, String headline, String detail, int colour) {
        int centreX = contentLeft() + contentWidth() / 2;
        int centreY = contentTop() + (contentBottom() - contentTop()) / 2 - 10;
        canvas.textCentred(headline, centreX, centreY, colour);
        if (detail != null && !detail.isEmpty()) {
            canvas.textCentred(canvas.truncate(detail, contentWidth()), centreX, centreY + 14,
                    Theme.TEXT_DIM);
        }
    }

    // ---- input -----------------------------------------------------------------

    public boolean mouseClicked(int mouseX, int mouseY) {
        for (Control control : controls) {
            if (control.enabled && control.contains(mouseX, mouseY)) {
                control.action.run();
                return true;
            }
        }
        return false;
    }

    /** Typed characters, for panels with a text field. */
    public boolean charTyped(char typed) {
        return false;
    }

    /** Key presses by GLFW code, for panels with a text field. */
    public boolean keyPressed(int keyCode) {
        return false;
    }

    /** Mouse wheel. Positive scrolls up, matching Minecraft's own convention. */
    public boolean mouseScrolled(double amount) {
        return false;
    }

    /**
     * Clipboard contents on Ctrl+V. The host reads the clipboard, because getting at it is
     * the one remaining thing that needs a Minecraft type.
     */
    public boolean pasteText(String text) {
        return false;
    }

    // ---- navigation ------------------------------------------------------------

    protected void navigateTo(Panel next) {
        this.requestedPanel = next;
    }

    protected void requestClose() {
        this.closeRequested = true;
    }

    /** Consumed by the host after each event, so navigation needs no Minecraft types here. */
    public Panel takeRequestedPanel() {
        Panel next = requestedPanel;
        requestedPanel = null;
        return next;
    }

    public boolean takeCloseRequest() {
        boolean requested = closeRequested;
        closeRequested = false;
        return requested;
    }
}
