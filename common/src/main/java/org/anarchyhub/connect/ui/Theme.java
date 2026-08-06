package org.anarchyhub.connect.ui;

/**
 * The one place colour, spacing and type decisions live.
 *
 * <h2>Why this interface is drawn rather than textured</h2>
 * Everything here is built from filled rectangles and text. That is a deliberate constraint,
 * and it buys two things at once.
 *
 * <p>It is the modern flat look — one dark surface, one accent, generous space, no bevels
 * pretending to be buttons. And it is the only drawing vocabulary that survived unchanged
 * from 1.21.4 to 26.2. Sprite and texture drawing was reworked repeatedly across that span,
 * and 26.2 added a Vulkan backend besides; {@code fill} and {@code drawString} did not move.
 * A textured skin would have needed per-version code for every screen.
 *
 * <p>The logo is the one texture, because a brand mark drawn at interface resolution reads as
 * blocks rather than as artwork. It is the exception that shows the rule is about cost: one
 * picture is one blit in each host, whereas a textured skin is one in every screen forever.
 *
 * <h2>Spacing</h2>
 * A 4px base unit, used at 1x, 2x, 3x and 6x. Nothing is positioned at an arbitrary offset:
 * if a gap is not one of these, it is a mistake.
 */
public final class Theme {

    private Theme() {
    }

    // ---- spacing ---------------------------------------------------------------
    public static final int UNIT = 4;
    public static final int GAP_TIGHT = UNIT;          // 4  — inside a row
    public static final int GAP = UNIT * 2;            // 8  — between related things
    public static final int GAP_WIDE = UNIT * 3;       // 12 — between groups
    public static final int PAD = UNIT * 4;            // 16 — panel padding
    public static final int GAP_SECTION = UNIT * 6;    // 24 — between sections

    // ---- structure -------------------------------------------------------------
    public static final int SIDEBAR_WIDTH = 132;
    public static final int HEADER_HEIGHT = 44;
    public static final int ROW_HEIGHT = 28;
    /** Reserved strip along the bottom for the action buttons and the list counter. */
    public static final int FOOTER_HEIGHT = 30;
    public static final int NAV_ITEM_HEIGHT = 22;
    public static final int LINE = 1;
    /** The mark in the header, sized so it and a 12px margin either side fill the 44px band. */
    public static final int LOGO_SIZE = 20;

    /** The window never grows past this, so the layout stays readable on a wide monitor. */
    public static final int MAX_PANEL_WIDTH = 520;
    public static final int MAX_PANEL_HEIGHT = 340;

    // ---- surfaces --------------------------------------------------------------
    /** Dims the game behind the panel without hiding it entirely. */
    public static final int SCRIM = 0xC00A0A0C;
    public static final int PANEL = 0xFF16171A;
    public static final int PANEL_RAISED = 0xFF1C1E22;
    public static final int ROW_HOVER = 0xFF23262C;
    public static final int ROW_SELECTED = 0xFF2A2E36;
    public static final int DIVIDER = 0xFF2A2D33;
    public static final int BORDER = 0xFF34383F;

    // ---- text ------------------------------------------------------------------
    public static final int TEXT = 0xFFE8E9EB;
    public static final int TEXT_MUTED = 0xFF9A9DA5;
    public static final int TEXT_DIM = 0xFF6B6E76;
    public static final int TEXT_ON_ACCENT = 0xFFFFFFFF;

    // ---- accent and status -----------------------------------------------------
    /** Exactly one accent. Anything that is not interactive does not get to use it. */
    public static final int ACCENT = 0xFF5B8CFF;
    public static final int ACCENT_DIM = 0xFF2F4A80;
    public static final int SUCCESS = 0xFF4ADE80;
    public static final int WARNING = 0xFFFBBF24;
    public static final int DANGER = 0xFFF87171;

    /**
     * Colour for a quota meter: calm until it is genuinely worth noticing.
     *
     * <p>The thresholds are low on purpose. At 300 requests a minute, dropping below a
     * quarter means something is polling far harder than this mod ever should, and that is
     * the moment worth colouring — not a routine dip.
     */
    public static int quotaColour(float fractionRemaining) {
        if (fractionRemaining <= 0.10f) {
            return DANGER;
        }
        if (fractionRemaining <= 0.25f) {
            return WARNING;
        }
        return SUCCESS;
    }

    /** Rank colours, so a roster is scannable without reading every label. */
    public static int rankColour(String rankName) {
        if (rankName == null) {
            return TEXT_MUTED;
        }
        return switch (rankName) {
            case "OWNER" -> 0xFFFFB347;
            case "OFFICER" -> 0xFF8B9DFF;
            case "RECRUITER" -> 0xFF6FD3C7;
            case "MEMBER" -> TEXT;
            case "TRIAL" -> TEXT_MUTED;
            case "ALLY" -> 0xFFB88BD9;
            default -> TEXT_DIM;
        };
    }

    /** Status colours for applications. */
    public static int statusColour(String statusName) {
        if (statusName == null) {
            return TEXT_MUTED;
        }
        return switch (statusName) {
            case "APPROVED" -> SUCCESS;
            case "REJECTED" -> DANGER;
            case "TRIAL", "INTERVIEW" -> WARNING;
            case "REVIEWING" -> ACCENT;
            case "PENDING" -> TEXT_MUTED;
            default -> TEXT_DIM;
        };
    }

    /** Blends two ARGB colours. Used for hover states so they stay in the same family. */
    public static int mix(int from, int to, float amount) {
        float t = Math.clamp(amount, 0f, 1f);
        int a = lerpChannel(from >>> 24, to >>> 24, t);
        int r = lerpChannel((from >> 16) & 0xFF, (to >> 16) & 0xFF, t);
        int g = lerpChannel((from >> 8) & 0xFF, (to >> 8) & 0xFF, t);
        int b = lerpChannel(from & 0xFF, to & 0xFF, t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lerpChannel(int from, int to, float t) {
        return Math.round(from + (to - from) * t);
    }

    /** Same colour at a different opacity, for disabled and pressed states. */
    public static int withAlpha(int colour, float alpha) {
        int a = Math.round(Math.clamp(alpha, 0f, 1f) * 255f);
        return (a << 24) | (colour & 0x00FFFFFF);
    }
}
