package com.dominiontrademarketing.kingdomcore.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Client only: the ONE look every Kingdom Core HUD piece shares, taken from the painted health, food and XP bars
 * (dark iron plate, bronze trim, gold accents). Play test 2026-12-17: "the shit on my screen does not go together",
 * with the party box, tracker and chips each drawn a different way. Party frames, the quest tracker and the HUD chips
 * all draw through here, so they read as one set, like the unit frames of an MMO.
 */
public final class HudStyle {
    /** Plate colours, sampled to sit next to the painted bars. */
    public static final int OUTLINE = 0xFF0B0A0E;
    public static final int TRIM = 0xFF8A6A3A;
    public static final int TRIM_LIGHT = 0xFFC9A04A;
    public static final int FILL = 0xC81A171F;
    public static final int GOLD = 0xFFFFD84A;
    public static final int HEADER = 0xFFE8C060;
    public static final int TEXT = 0xFFF0ECE4;
    public static final int MUTED = 0xFFA8A298;
    public static final int GOOD = 0xFF8FE08F;

    private HudStyle() {}

    /** A framed plate: dark outline, bronze trim, translucent iron fill, a light top edge and gold corner studs. */
    public static void plate(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, OUTLINE);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, TRIM);
        g.fill(x, y, x + w, y + h, 0xFF0E0C12);
        g.fill(x, y, x + w, y + h, FILL);
        g.fill(x, y, x + w, y + 1, 0x30FFFFFF);
        int[][] studs = {{x - 2, y - 2}, {x + w, y - 2}, {x - 2, y + h}, {x + w, y + h}};
        for (int[] s : studs) g.fill(s[0], s[1], s[0] + 2, s[1] + 2, TRIM_LIGHT);
    }

    /** A plate's title, in gold capitals with a rule to the right edge, like the section heads of the menus. */
    public static void header(GuiGraphics g, Font font, String text, int x, int y, int right) {
        String t = text.toUpperCase(java.util.Locale.ROOT);
        g.drawString(font, t, x, y, HEADER, true);
        int rx = x + font.width(t) + 4;
        if (rx < right) g.fill(rx, y + 4, right, y + 5, 0x60C9A04A);
    }

    /** A one-line chip (armor, coins, air): a small plate with text. Returns its width. */
    public static int chip(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int w = font.width(text) + 6;
        plate(g, x, y, w, 10);
        g.drawString(font, text, x + 3, y + 1, color, true);
        return w;
    }

    /** Text with a 1 px black outline, readable on any bar or background. The outline takes the text's alpha. */
    public static void outlined(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int outline = color & 0xFF000000;
        for (int[] o : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) g.drawString(font, text, x + o[0], y + o[1], outline, false);
        g.drawString(font, text, x, y, color, false);
    }

    /** {@code text} cut to {@code width} px with "…" when it had to be cut (names never run into numbers). */
    public static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
