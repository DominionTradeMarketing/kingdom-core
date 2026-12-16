package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Where an NPC dialog's buttons go so the whole panel fits on screen: one column when there's room, two columns
 * when there are many, and a scrolling list (with the rest reached by the mouse wheel) when even that won't fit.
 * Plain math, no game classes, so it is unit tested.
 */
public final class DialogLayout {
    public static final int BUTTON_H = 20;
    public static final int GAP = 4;
    public static final int HEADER = 34;
    public static final int MARGIN = 6;

    /** Panel size and button grid. {@code visibleRows} of {@code rows} are shown at once. */
    public record Fit(int panelW, int panelH, int left, int top, int columns, int rows, int visibleRows, int buttonW) {
        public boolean scrolls() {
            return visibleRows < rows;
        }

        /** Top edge of the first button. */
        public int buttonsTop(int textLines) {
            return top + HEADER + textLines * 10 + 6;
        }
    }

    private DialogLayout() {}

    public static Fit fit(int screenW, int screenH, int textLines, int buttons) {
        int maxH = screenH - 2 * MARGIN;
        int fixed = HEADER + textLines * 10 + 6 + 6;
        int columns = 1;
        int panelW = Math.min(320, screenW - 20);
        int rows = buttons;
        if (fixed + rows * (BUTTON_H + GAP) > maxH && buttons > 3) {
            columns = 2;
            panelW = Math.min(440, screenW - 20);
            rows = (buttons + 1) / 2;
        }
        int room = Math.max(1, (maxH - fixed) / (BUTTON_H + GAP));
        int visible = Math.min(rows, room);
        int panelH = fixed + visible * (BUTTON_H + GAP);
        int left = (screenW - panelW) / 2;
        int top = Math.max(MARGIN, (screenH - panelH) / 2);
        int buttonW = columns == 1 ? panelW - 40 : (panelW - 40 - GAP) / 2;
        return new Fit(panelW, panelH, left, top, columns, rows, visible, buttonW);
    }
}
