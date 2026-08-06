package org.anarchyhub.connect.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The complete drawing vocabulary this mod uses, with no Minecraft types in it.
 *
 * <p>This interface exists because of a real, verified break. Up to 1.21.11 screens drew
 * through {@code GuiGraphics.drawString(...)}; in 26.1 Minecraft moved to an extract-then-render
 * pipeline where {@code GuiGraphics} does not exist at all and drawing goes through
 * {@code GuiGraphicsExtractor.text(...)}. The {@code Screen} constructor changed in the same
 * release. Nothing that names those types can compile against both.
 *
 * <p>What did <em>not</em> change is the shape of the two calls that matter:
 * {@code fill(int,int,int,int,int)} is identical on both, and {@code text}/{@code drawString}
 * differ only in name. So the split is narrow enough to bridge here, and every screen, every
 * layout rule and every hit test stays in shared code above this line. Each Minecraft version
 * supplies roughly sixty lines implementing it.
 *
 * <p>Deliberately absent: sprites, matrix transforms and vanilla widgets. Those are exactly the
 * areas that were reworked repeatedly across this version span, and the flat design in
 * {@link Theme} does not need any of them.
 *
 * <p>{@link #logo} is the single exception, and it is worth understanding why it was allowed.
 * The mark is artwork rather than interface, so at one interface pixel of detail it reads as
 * blocks on a display that draws the interface at two to four times that. It costs one blit
 * call in each host and nothing anywhere else — no screen, no layout rule and no other control
 * needs a texture, so the exception stays one line rather than spreading.
 */
public interface Canvas {

    /** Fills the rectangle from (x1,y1) inclusive to (x2,y2) exclusive with an ARGB colour. */
    void fill(int x1, int y1, int x2, int y2, int argb);

    /** Draws unshadowed text with its top-left corner at (x,y). */
    void text(String value, int x, int y, int argb);

    /** Width of the string in pixels, for truncation and right alignment. */
    int textWidth(String value);

    /** Height of one line of text, including its leading. */
    int lineHeight();

    /**
     * Draws the AnarchyHub mark as a square {@code size} pixels on a side, top left at (x,y).
     *
     * <p>The one picture in a vocabulary that is otherwise rectangles and text, and the reason
     * it earns the exception is resolution. Painted as rectangles a mark gets one interface
     * pixel of detail, and Minecraft draws the interface at two to four display pixels per
     * interface pixel, so every one of those arrives as a visible block. A texture is sampled
     * at the display's own resolution instead.
     *
     * <p>The smoothing that makes that worth doing is asked for in the artwork's {@code .mcmeta}
     * rather than in code, so neither host has to configure a filter, and the two blit calls
     * stay a single line each.
     */
    void logo(int x, int y, int size);

    // ---- conveniences built from the two primitives above ----------------------

    default void textRight(String value, int right, int y, int argb) {
        text(value, right - textWidth(value), y, argb);
    }

    default void textCentred(String value, int centreX, int y, int argb) {
        text(value, centreX - textWidth(value) / 2, y, argb);
    }

    default void rect(int x, int y, int width, int height, int argb) {
        fill(x, y, x + width, y + height, argb);
    }

    default void outline(int x, int y, int width, int height, int argb) {
        fill(x, y, x + width, y + Theme.LINE, argb);
        fill(x, y + height - Theme.LINE, x + width, y + height, argb);
        fill(x, y, x + Theme.LINE, y + height, argb);
        fill(x + width - Theme.LINE, y, x + width, y + height, argb);
    }

    default void divider(int x, int y, int width) {
        fill(x, y, x + width, y + Theme.LINE, Theme.DIVIDER);
    }

    /**
     * Breaks text into lines that each fit the given width, splitting on spaces.
     *
     * <p>A single word longer than the line — a pasted link, most often — is broken by
     * character rather than allowed to overflow.
     *
     * <p>A newline is a hard break and survives as it was typed, blank ones included, so a
     * post laid out in paragraphs reads the way its author left it.
     */
    default List<String> wrap(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return lines;
        }
        // The -1 keeps trailing empties, which is what lets a just-typed Enter show up as the
        // new empty line the person who pressed it is expecting to type into.
        for (String paragraph : text.replace("\r", "").split("\n", -1)) {
            int startedAt = lines.size();
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ")) {
                if (word.isEmpty()) {
                    continue;
                }
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (textWidth(candidate) <= maxWidth) {
                    line.setLength(0);
                    line.append(candidate);
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                if (textWidth(word) <= maxWidth) {
                    line.append(word);
                    continue;
                }
                StringBuilder chunk = new StringBuilder();
                for (int i = 0; i < word.length(); i++) {
                    if (textWidth(chunk.toString() + word.charAt(i)) > maxWidth
                            && !chunk.isEmpty()) {
                        lines.add(chunk.toString());
                        chunk.setLength(0);
                    }
                    chunk.append(word.charAt(i));
                }
                line.append(chunk);
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
            }
            if (lines.size() == startedAt) {
                lines.add("");
            }
        }
        return lines;
    }

    /**
     * Cuts text to fit, ending in an ellipsis. Handles, clan names and post bodies are
     * player supplied and unbounded; without this a long one runs past the panel edge.
     */
    default String truncate(String value, int maxWidth) {
        if (value == null) {
            return "";
        }
        if (textWidth(value) <= maxWidth) {
            return value;
        }
        int room = maxWidth - textWidth("...");
        if (room <= 0) {
            return "...";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            if (textWidth(out.toString() + value.charAt(i)) > room) {
                break;
            }
            out.append(value.charAt(i));
        }
        return out + "...";
    }
}
