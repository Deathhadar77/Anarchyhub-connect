package org.anarchyhub.connect.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CanvasWrapTest {

    /** Every character six pixels wide, which is close enough to Minecraft's font to test with. */
    private final Canvas canvas = new Canvas() {
        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
        }

        @Override
        public void text(String value, int x, int y, int argb) {
        }

        @Override
        public int textWidth(String value) {
            return value.length() * 6;
        }

        @Override
        public int lineHeight() {
            return 9;
        }

        @Override
        public void logo(int x, int y, int size) {
        }
    };

    @Test
    void keepsATypedLineBreakAsABreak() {
        assertEquals(List.of("one", "two"), canvas.wrap("one\ntwo", 600));
    }

    @Test
    void keepsTheBlankLineBetweenTwoParagraphs() {
        assertEquals(List.of("one", "", "two"), canvas.wrap("one\n\ntwo", 600));
    }

    @Test
    void endsWithAnEmptyLineWhileTheReturnKeyIsStillWarm() {
        // The line someone just made by pressing Enter has to be visible, or the key looks broken.
        assertEquals(List.of("one", ""), canvas.wrap("one\n", 600));
    }

    @Test
    void stillWrapsOnWidthInsideAParagraph() {
        assertEquals(List.of("aaa", "bbb"), canvas.wrap("aaa bbb", 20));
    }

    @Test
    void treatsWindowsLineEndingsAsOneBreakRatherThanTwo() {
        assertEquals(List.of("one", "two"), canvas.wrap("one\r\ntwo", 600));
    }
}
