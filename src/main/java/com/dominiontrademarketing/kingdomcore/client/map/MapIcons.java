package com.dominiontrademarketing.kingdomcore.client.map;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Client only: the one small icon per kind of place on the maps. Every icon is the same 11 x 11 pixel badge (a dark
 * ring, a fill colour for the kind and a 5 x 5 white glyph), so the map reads as one set, the way WoW's and ESO's map
 * icons do: you learn the colour and shape once and never need to read a letter. The quest target is a gold diamond
 * instead of a round badge, so it stands out from every place icon. Town buildings are only a small dot: they show
 * when you zoom in on the town, where their names say the rest. Drawn with plain fills, so they stay crisp at any size.
 */
public final class MapIcons {
    public static final int SIZE = 11;

    private static final int RING = 0xFF15110C;
    private static final boolean[][] CIRCLE = new boolean[SIZE][SIZE];
    private static final boolean[][] CIRCLE_EDGE = new boolean[SIZE][SIZE];
    private static final boolean[][] DIAMOND = new boolean[SIZE][SIZE];
    private static final boolean[][] DIAMOND_EDGE = new boolean[SIZE][SIZE];

    static {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double dx = x - 5, dy = y - 5, d = Math.sqrt(dx * dx + dy * dy);
                CIRCLE[y][x] = d <= 5.4;
                CIRCLE_EDGE[y][x] = d > 4.3 && d <= 5.4;
                int m = Math.abs(x - 5) + Math.abs(y - 5);
                DIAMOND[y][x] = m <= 5;
                DIAMOND_EDGE[y][x] = m == 5;
            }
        }
    }

    // 5 x 5 glyphs, drawn in the middle of the badge
    private static final String[] KEEP = {"w.w.w", "wwwww", "wwwww", "ww.ww", "ww.ww"};
    private static final String[] SKULL = {".www.", "wwwww", "w.w.w", "wwwww", ".w.w."};
    private static final String[] UNKNOWN = {".www.", "w...w", "..ww.", ".....", "..w.."};
    private static final String[] CROWN = {"w.w.w", "w.w.w", "wwwww", "wwwww", "....."};
    private static final String[] SHIELD = {"wwwww", "wwwww", "wwwww", ".www.", "..w.."};
    private static final String[] GEM = {"..w..", ".www.", "wwwww", ".www.", "..w.."};
    private static final String[] TOWER = {"w.w.w", "wwwww", ".www.", ".w.w.", ".www."};
    private static final String[] BANG = {"..w..", "..w..", "..w..", ".....", "..w.."};

    private MapIcons() {}

    /** The badge colour for a kind (RGB, opaque). */
    public static int color(String kind, boolean known) {
        return switch (kind) {
            case "town" -> 0xFFD9A63A;
            case "gate" -> known ? 0xFFC0392B : 0xFF6A6A6A;
            case "kingdom" -> 0xFF9254C8;
            case "clan" -> 0xFF3D7FD6;
            case "site" -> known ? 0xFF2F9E68 : 0xFF6A6A6A;
            case "tower" -> 0xFF6FD3E0;
            case "goal" -> 0xFFFFD84A;
            default -> 0xFFE8E8E8;
        };
    }

    /** What the Map key and tooltips call a kind. */
    public static String kindName(String kind, boolean known) {
        return switch (kind) {
            case "town" -> "Town";
            case "building" -> "Town building";
            case "gate" -> known ? "Boss gate" : "Boss gate, not found yet";
            case "kingdom" -> "Your kingdom";
            case "clan" -> "Clan kingdom";
            case "site" -> known ? "Wild site" : "Wild site, not visited yet";
            case "tower" -> "Watchtower";
            case "goal" -> "Quest target";
            default -> "";
        };
    }

    /**
     * Draws the icon for {@code kind} centred on {@code cx, cy} in the current pose, each icon pixel {@code px} units
     * wide. {@code alpha} 0-255 fades it (hidden-by-toggle rows in the key are drawn faded).
     */
    public static void draw(GuiGraphics g, String kind, boolean known, float cx, float cy, float px, int alpha) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.scale(px, px, 1);
        int a = (alpha & 0xFF) << 24;
        if (kind.equals("building")) {
            g.fill(-2, -2, 3, 3, a | (RING & 0xFFFFFF));
            g.fill(-1, -1, 2, 2, a | 0xF2EEE4);
            pose.popPose();
            return;
        }
        boolean diamond = kind.equals("goal");
        boolean[][] shape = diamond ? DIAMOND : CIRCLE, edge = diamond ? DIAMOND_EDGE : CIRCLE_EDGE;
        int fill = color(kind, known) & 0xFFFFFF;
        int shade = darker(fill);
        for (int y = 0; y < SIZE; y++) {
            // one fill per run of same-coloured pixels in the row
            int x = 0;
            while (x < SIZE) {
                int c = pixel(shape, edge, x, y, fill, shade);
                int start = x;
                while (x < SIZE && pixel(shape, edge, x, y, fill, shade) == c) x++;
                if (c != 0) g.fill(start - 5, y - 5, x - 5, y - 4, a | (c & 0xFFFFFF));
            }
        }
        String[] glyph = switch (kind) {
            case "town" -> KEEP;
            case "gate" -> known ? SKULL : UNKNOWN;
            case "kingdom" -> CROWN;
            case "clan" -> SHIELD;
            case "site" -> GEM;
            case "tower" -> TOWER;
            case "goal" -> BANG;
            default -> null;
        };
        if (glyph != null) {
            int ink = diamond ? 0x2A1E05 : 0xFFFFFF;
            for (int y = 0; y < 5; y++) {
                for (int x = 0; x < 5; x++) {
                    if (glyph[y].charAt(x) == 'w') g.fill(x - 2, y - 2, x - 1, y - 1, a | ink);
                }
            }
        }
        pose.popPose();
    }

    /** 0 for no pixel, else the RGB there: the ring, a darker lower half for depth, or the fill. */
    private static int pixel(boolean[][] shape, boolean[][] edge, int x, int y, int fill, int shade) {
        if (!shape[y][x]) return 0;
        if (edge[y][x]) return RING;
        return y >= 7 ? shade : fill;
    }

    private static int darker(int rgb) {
        int r = (rgb >> 16) & 0xFF, gg = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return ((r * 3 / 4) << 16) | ((gg * 3 / 4) << 8) | (b * 3 / 4);
    }
}
