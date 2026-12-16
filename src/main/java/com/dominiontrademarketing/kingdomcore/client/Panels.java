package com.dominiontrademarketing.kingdomcore.client;

import net.minecraft.client.gui.GuiGraphics;

/** Client only: shared drawing for Kingdom Core screens. */
final class Panels {
    /** {@code text} cut to {@code width} pixels, ending in "..." when it had to be cut. */
    static String fit(net.minecraft.client.gui.Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }

    private Panels() {}

    /** A dark panel with a gold edge. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF0B0B10);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF8A6A2A);
        g.fill(x, y, x + w, y + h, 0xF01C1A22);
        g.fill(x, y, x + w, y + 1, 0xFFE0B040);
    }

    /** A square slot with a coloured border. */
    static void slot(GuiGraphics g, int x, int y, int size, int border, int fill) {
        g.fill(x - 1, y - 1, x + size + 1, y + size + 1, border);
        g.fill(x, y, x + size, y + size, fill);
    }
}
