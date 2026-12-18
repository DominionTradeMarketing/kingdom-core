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

    /** The shared screen panel (docs/ui-design-system.md): dark, nearly opaque, bronze trim, gold studs. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        HudStyle.screenPanel(g, x, y, w, h);
    }

    /**
     * An open book on a desk, after the person's Gemini page design (kingdoms/concept/41): a leather cover with gold
     * corner caps round two parchment pages and a spine down the middle.
     */
    static void book(GuiGraphics g, int x, int y, int w, int h) {
        // leather cover
        g.fill(x - 6, y - 6, x + w + 6, y + h + 6, 0xFF2A160A);
        g.fill(x - 5, y - 5, x + w + 5, y + h + 5, 0xFF6B3D1E);
        g.fill(x - 3, y - 3, x + w + 3, y + h + 3, 0xFF4E2A12);
        // page edges and parchment
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFB89B6A);
        g.fill(x, y, x + w, y + h, 0xFFEADBB8);
        g.fill(x, y, x + w, y + 3, 0xFFDCCAA2);
        g.fill(x, y + h - 3, x + w, y + h, 0xFFD6C296);
        // the spine
        int mid = x + w / 2;
        g.fill(mid - 3, y, mid - 1, y + h, 0x18000000);
        g.fill(mid - 1, y, mid + 1, y + h, 0x40603010);
        g.fill(mid + 1, y, mid + 3, y + h, 0x18000000);
        // gold corner caps
        int c = 11;
        int[][] corners = {{x - 6, y - 6}, {x + w + 6 - c, y - 6}, {x - 6, y + h + 6 - c}, {x + w + 6 - c, y + h + 6 - c}};
        for (int[] k : corners) {
            g.fill(k[0], k[1], k[0] + c, k[1] + c, 0xFF8C6414);
            g.fill(k[0] + 1, k[1] + 1, k[0] + c - 1, k[1] + c - 1, 0xFFE2B33C);
            g.fill(k[0] + 3, k[1] + 3, k[0] + c - 3, k[1] + c - 3, 0xFFF4D06A);
        }
        // clasp on the right edge
        int cy = y + h / 2;
        g.fill(x + w + 2, cy - 9, x + w + 8, cy + 9, 0xFF8C6414);
        g.fill(x + w + 3, cy - 8, x + w + 7, cy + 8, 0xFFE2B33C);
    }

    /** Dark ink for text on parchment, from the bright colours the dark panels use. */
    static int ink(int color) {
        return switch (color) {
            case 0xFFFFFFFF -> 0xFF3B2614;
            case 0xFFFFD84A -> 0xFF8A3F0C;
            // every ink reads at 4.5:1 or better on the parchment (0xFFEADBB8), also on a tinted row
            case 0xFFB0B0B0, 0xFF909090, 0xFF808080, 0xFF707070 -> 0xFF5E4C34;
            case 0xFFFF7070, 0xFFD04040 -> 0xFF9A2418;
            case 0xFF8FD18F, 0xFF3C8C3C -> 0xFF28601A;
            case 0xFF8A5A0C, 0xFFB07A10 -> 0xFF7A4E08;
            default -> color;
        };
    }

    /**
     * {@code text} with its formatting codes turned into inks that read on parchment (4.5:1 or better). Vanilla's own
     * dark codes don't: dark green is 2.3:1 there.
     */
    static net.minecraft.network.chat.Component inkText(String text) {
        net.minecraft.network.chat.MutableComponent out = net.minecraft.network.chat.Component.empty();
        StringBuilder run = new StringBuilder();
        int color = -1;
        boolean bold = false;
        for (int i = 0; i <= text.length(); i++) {
            boolean code = i < text.length() - 1 && text.charAt(i) == '§';
            if (i < text.length() && !code) {
                run.append(text.charAt(i));
                continue;
            }
            if (run.length() > 0) {
                int c = color;
                boolean b = bold;
                out.append(net.minecraft.network.chat.Component.literal(run.toString()).withStyle(st -> (c < 0 ? st : st.withColor(c)).withBold(b)));
                run.setLength(0);
            }
            if (!code) break;
            switch (Character.toLowerCase(text.charAt(++i))) {
                case 'a', '2' -> color = 0x28601A;
                case 'c', '4' -> color = 0x9A2418;
                case '7', '8' -> color = 0x5E4C34;
                case 'e', '6' -> color = 0x7A4E08;
                case 'b', '3', '9', '1' -> color = 0x1F4F8A;
                case 'l' -> bold = true;
                case 'f', 'r' -> {
                    color = -1;
                    bold = false;
                }
                default -> { }
            }
        }
        return out;
    }

    /** A square slot with a coloured border. */
    static void slot(GuiGraphics g, int x, int y, int size, int border, int fill) {
        g.fill(x - 1, y - 1, x + size + 1, y + size + 1, border);
        g.fill(x, y, x + size, y + size, fill);
    }
}
