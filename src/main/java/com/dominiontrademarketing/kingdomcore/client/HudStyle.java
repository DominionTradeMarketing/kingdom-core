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
    /** Secondary text (subtitles, details). 9:1 on the plate. */
    public static final int MUTED = 0xFFBDB5A8;
    /** Can do / owned / better. */
    public static final int GOOD = 0xFF8FE08F;
    /** Can't afford / danger / worse. */
    public static final int BAD = 0xFFFF7A6A;
    /** Where to go: places, distances, directions. */
    public static final int WHERE = 0xFF8CC8FF;
    /** Hints and disabled text only (never needed info): 4.9:1 on the plate, the CI check allows 3:1 for it. */
    public static final int DISABLED = 0xFF8A8378;
    /** Fills of the shared screen parts (docs/ui-design-system.md). */
    public static final int PANEL = 0xF616141A;
    public static final int BAR = 0xFF211C27;
    public static final int BAR_LINE = 0xFF4A3A22;
    public static final int ROW = 0xFF221E28;
    public static final int ROW_HOVER = 0xFF2C2733;
    public static final int ROW_SELECTED = 0xFF3A2F1C;
    public static final int PANE = 0xFF1B1820;
    public static final int KEY = 0xFF3A3542;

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

    // ------------------------------------------------------------ screen parts (docs/ui-design-system.md)

    /**
     * A colour the server picked, made light enough to read on the panel (4.5:1): blended toward white until it is.
     * Keeps the hue, so green still means good and red bad.
     */
    public static int readableColor(int color) {
        int c = color & 0xFFFFFF;
        double panel = Readability.luminance(0x16141A);
        for (int i = 0; i < 10; i++) {
            double l = Readability.luminance(c);
            if ((l + 0.05) / (panel + 0.05) >= 4.6) break;
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            r += (255 - r) / 5;
            g += (255 - g) / 5;
            b += (255 - b) / 5;
            c = (r << 16) | (g << 8) | b;
        }
        return (color & 0xFF000000) | c;
    }

    /**
     * Server text made readable on the dark panels: the dark formatting codes (black, dark grey, dark blue, blue, dark
     * green, dark aqua, dark red, dark purple) become their light versions. Dark grey (2.5:1) and blue (3.6:1) fail
     * the 4.5:1 rule.
     */
    public static String readable(String text) {
        if (text == null || text.indexOf('\u00A7') < 0) return text;
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c);
            if (c != '\u00A7' || i + 1 >= text.length()) continue;
            char code = Character.toLowerCase(text.charAt(++i));
            out.append(switch (code) {
                case '0', '8' -> '7';
                case '1', '9', '3' -> 'b';
                case '2' -> 'a';
                case '4' -> 'c';
                case '5' -> 'd';
                default -> code;
            });
        }
        return out.toString();
    }

    /**
     * The biggest text scale up to {@code wanted} whose font pixels land on whole screen pixels at the current GUI scale
     * (1.5x at GUI scale 3 would be 4.5 px and smear; this gives 1.33x = 4 px). Never below 1x.
     */
    public static float crispScale(float wanted) {
        double gs = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        int px = (int) Math.floor(wanted * gs + 1e-4);
        return (float) Math.max(1.0, px / gs);
    }

    /** Height of a screen's header bar and footer bar. */
    public static final int HEADER_H = 22;
    public static final int FOOTER_H = 16;

    /** A whole screen panel: the plate look, but nearly opaque, so the world behind never shows through text. */
    public static void screenPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, OUTLINE);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, TRIM);
        g.fill(x, y, x + w, y + h, 0xFF0E0C12);
        g.fill(x, y, x + w, y + h, PANEL);
        int[][] studs = {{x - 2, y - 2}, {x + w, y - 2}, {x - 2, y + h}, {x + w, y + h}};
        for (int[] s : studs) g.fill(s[0], s[1], s[0] + 2, s[1] + 2, TRIM_LIGHT);
    }

    /** The header bar across the top of a panel ({@link #HEADER_H} tall) with its bronze line under it. */
    public static void headerBar(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BAR);
        g.fill(x, y + h, x + w, y + h + 1, BAR_LINE);
    }

    /** The footer bar along the bottom of a panel ({@link #FOOTER_H} tall). */
    public static void footerBar(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + FOOTER_H, BAR);
        g.fill(x, y, x + w, y + 1, BAR_LINE);
    }

    /**
     * Key hints in a footer: pairs of {key, what it does}, drawn as keycaps ("[Esc] Close  [1-9] Choose"). Returns the x
     * after the last hint. Pairs that don't fit in {@code right} are left out.
     */
    public static int keyHints(GuiGraphics g, Font font, int x, int y, int right, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            int need = font.width(pairs[i]) + 6 + 3 + font.width(pairs[i + 1]) + 8;
            if (x + need > right) break;
            x = keycap(g, font, pairs[i], x, y);
            g.drawString(font, pairs[i + 1], x + 3, y + 2, MUTED, false);
            x += 3 + font.width(pairs[i + 1]) + 8;
        }
        return x;
    }

    /** A key drawn as a small keycap, 11 px tall. Returns its right edge. */
    public static int keycap(GuiGraphics g, Font font, String key, int x, int y) {
        int w = font.width(key) + 6;
        g.fill(x, y, x + w, y + 11, OUTLINE);
        g.fill(x + 1, y, x + w - 1, y + 10, KEY);
        g.fill(x + 1, y, x + w - 1, y + 1, 0xFF5A5466);
        g.drawString(font, key, x + 3, y + 2, TEXT, false);
        return x + w;
    }

    /** A button face in the shared look: gold for the one main action, dark for the rest, dimmed when it can't be used. */
    public static void button(GuiGraphics g, Font font, String label, int x, int y, int w, int h, boolean primary, boolean hover, boolean active) {
        g.fill(x, y, x + w, y + h, OUTLINE);
        int edge = !active ? 0xFF2C2934 : primary ? (hover ? TRIM_LIGHT : TRIM) : (hover ? 0xFF6A6276 : 0xFF3A3542);
        int face = !active ? 0xFF1C1A22 : primary ? (hover ? 0xFF5A4724 : 0xFF4A3A1E) : (hover ? 0xFF353040 : 0xFF2A2632);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, edge);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, face);
        if (active) g.fill(x + 2, y + 2, x + w - 2, y + 3, primary ? TRIM_LIGHT : 0xFF5A5466);
        String t = fit(font, label, w - 6);
        int color = !active ? DISABLED : primary ? GOLD : hover ? 0xFFFFE080 : TEXT;
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, color, false);
    }

    /**
     * A tab face (Buy / Sell / Buyback, item categories): the chosen tab is dark gold with gold text and a gold line
     * under it, the others are dark with secondary text that lights up on hover.
     */
    public static void tab(GuiGraphics g, Font font, String label, int x, int y, int w, int h, boolean selected, boolean hover) {
        g.fill(x, y, x + w, y + h, OUTLINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, selected ? ROW_SELECTED : hover ? ROW_HOVER : ROW);
        if (selected) g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, GOLD);
        String t = fit(font, label, w - 6);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2 - (selected ? 1 : 0), selected ? GOLD : hover ? TEXT : MUTED, false);
    }

    /** A selectable list row: dark, lighter on hover, dark gold with a gold bar on the left when selected. */
    public static void row(GuiGraphics g, int x, int y, int w, int h, boolean selected, boolean hover) {
        g.fill(x, y, x + w, y + h, selected ? ROW_SELECTED : hover ? ROW_HOVER : ROW);
        if (selected || hover) g.fill(x, y, x + 2, y + h, selected ? GOLD : TRIM);
    }

    /** A small coloured tag ("Ready", "Lv 5", "New") with dark text-safe fill. Returns its width. */
    public static int tag(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int w = font.width(text) + 6;
        int fill = color == GOOD ? 0xFF1F3A1F : color == BAD ? 0xFF3E1F1C : color == WHERE ? 0xFF1C2C3E : color == GOLD ? 0xFF3A2F14 : 0xFF2C2934;
        g.fill(x, y, x + w, y + 11, fill);
        g.drawString(font, text, x + 3, y + 2, color, false);
        return w;
    }

    /**
     * The breadcrumb in a header: earlier screens in secondary text, the current one in gold, joined by ">". Earlier
     * steps are dropped from the front when it doesn't fit.
     */
    public static void breadcrumb(GuiGraphics g, Font font, java.util.List<String> trail, String current, int x, int y, int right) {
        java.util.List<String> parts = new java.util.ArrayList<>(trail);
        String sep = " > ";
        while (!parts.isEmpty()) {
            int w = font.width(current);
            for (String p : parts) w += font.width(p) + font.width(sep);
            if (x + w <= right) break;
            parts.remove(0);
        }
        for (String p : parts) {
            g.drawString(font, p, x, y, MUTED, false);
            x += font.width(p);
            g.drawString(font, sep, x, y, DISABLED, false);
            x += font.width(sep);
        }
        g.drawString(font, fit(font, current, right - x), x, y, GOLD, false);
    }
}
