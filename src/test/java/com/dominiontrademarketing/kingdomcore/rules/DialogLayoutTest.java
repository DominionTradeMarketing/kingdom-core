package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DialogLayoutTest {
    /** Scaled GUI sizes players actually get: 1280x720 at GUI scale 3, 1920x1080 at 4, 1366x768 at 3, and bigger. */
    private static final int[][] SCREENS = {{427, 240}, {480, 270}, {455, 256}, {640, 360}, {960, 540}};

    @Test
    void everyButtonIsOnScreen() {
        for (int[] s : SCREENS) {
            for (int lines = 0; lines <= 8; lines++) {
                for (int n = 1; n <= 16; n++) {
                    DialogLayout.Fit f = DialogLayout.fit(s[0], s[1], lines, n);
                    String where = s[0] + "x" + s[1] + " lines=" + lines + " buttons=" + n;
                    assertTrue(f.top() >= 0 && f.top() + f.panelH() <= s[1], "panel off screen at " + where);
                    assertTrue(f.left() >= 0 && f.left() + f.panelW() <= s[0], "panel too wide at " + where);
                    int bottom = f.buttonsTop(lines) + f.visibleRows() * (DialogLayout.BUTTON_H + DialogLayout.GAP);
                    assertTrue(bottom <= f.top() + f.panelH(), "buttons below the panel at " + where);
                    assertTrue(f.visibleRows() >= 1, "no buttons shown at " + where);
                    assertEquals(n, Math.min(n, f.rows() * f.columns()), "buttons lost at " + where);
                    assertTrue(f.buttonW() >= 120, "buttons too narrow to read at " + where);
                }
            }
        }
    }

    @Test
    void smallDialogsStayOneColumn() {
        DialogLayout.Fit f = DialogLayout.fit(480, 270, 2, 3);
        assertEquals(1, f.columns());
        assertFalse(f.scrolls());
    }

    @Test
    void gateGuardListFitsWithoutScrollingOn1080p() {
        // The Gate Guard lists every town NPC (10 buttons) under a 1-line greeting.
        DialogLayout.Fit f = DialogLayout.fit(480, 270, 1, 10);
        assertEquals(2, f.columns());
        assertFalse(f.scrolls());
    }
}
