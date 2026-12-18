package com.dominiontrademarketing.kingdomcore.client.map;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/**
 * Client only: biome region names for Xaero's world map (sent by world/BiomeRegions once per login). Drawn like the
 * region names on a fantasy map: big, spaced, italic, no box, only where the area is big enough on screen to hold
 * its name, and never over a landmark name. Plus the biome under the mouse at the bottom of the map.
 */
public final class BiomeLabels {
    /** One named area: biome id, label spot and area in square blocks. */
    public record Label(String biome, int x, int z, int area) {}

    private static volatile List<Label> labels = List.of();
    private static volatile String[] ids = new String[0];
    private static volatile int[] grid = new int[0];
    private static volatile int gx0, gz0, gStep, gSize;
    /** Names drawn on the last world map frame (play test). */
    private static int lastDrawn;

    private BiomeLabels() {}

    public static void receive(JsonObject o) {
        JsonArray b = o.getAsJsonArray("biomes");
        String[] newIds = new String[b.size()];
        for (int i = 0; i < newIds.length; i++) newIds[i] = b.get(i).getAsString();
        List<Label> out = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("labels")) {
            JsonArray l = e.getAsJsonArray();
            int bi = l.get(0).getAsInt();
            if (bi >= 0 && bi < newIds.length) out.add(new Label(newIds[bi], l.get(1).getAsInt(), l.get(2).getAsInt(), l.get(3).getAsInt()));
        }
        int size = o.get("grid_size").getAsInt();
        int[] g = new int[size * size];
        int at = 0;
        for (String pair : o.get("grid").getAsString().split(",")) {
            if (pair.isEmpty()) continue;
            int colon = pair.indexOf(':');
            int v = Integer.parseInt(pair.substring(0, colon), 36), run = Integer.parseInt(pair.substring(colon + 1), 36);
            for (int k = 0; k < run && at < g.length; k++) g[at++] = v;
        }
        ids = newIds;
        grid = g;
        gx0 = o.get("x0").getAsInt();
        gz0 = o.get("z0").getAsInt();
        gStep = o.get("grid_step").getAsInt();
        gSize = size;
        labels = List.copyOf(out);
    }

    public static void clear() {
        labels = List.of();
        ids = new String[0];
        grid = new int[0];
        gSize = 0;
    }

    public static List<Label> all() {
        return labels;
    }

    public static int lastDrawn() {
        return lastDrawn;
    }

    /** "Poppy Fields" for "regions_unexplored:poppy_fields": the game's own biome name, or the id made readable. */
    public static String name(String id) {
        int c = id.indexOf(':');
        String key = "biome." + id.substring(0, c) + "." + id.substring(c + 1).replace('/', '.');
        if (I18n.exists(key)) return I18n.get(key);
        StringBuilder sb = new StringBuilder();
        for (String w : id.substring(c + 1).split("[_/]")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    /** The biome at a block, from the coarse grid (64 blocks), or null outside it. */
    @Nullable
    public static String biomeAt(double x, double z) {
        int[] g = grid;
        if (gSize == 0 || g.length == 0) return null;
        int col = (int) Math.floor((x - gx0) / gStep), row = (int) Math.floor((z - gz0) / gStep);
        if (col < 0 || row < 0 || col >= gSize || row >= gSize) return null;
        int v = g[row * gSize + col];
        String[] i = ids;
        return v >= 0 && v < i.length ? i[v] : null;
    }

    /**
     * Draws region names on the open world map. {@code cam} is Xaero's camera (x, z, window pixels per block),
     * {@code taken} the boxes already used by landmark names (in GUI pixels). Returns how many were drawn.
     */
    static int draw(GuiGraphics g, Font font, double[] cam, int screenW, int screenH, double guiScale, List<float[]> taken) {
        int drawn = 0;
        double pxPerBlock = cam[2] / guiScale; // GUI pixels per block
        for (Label l : labels) {
            double[] p = WorldMapLabels.toGui(cam, l.x() + 0.5, l.z() + 0.5);
            if (p[0] < -100 || p[1] < -40 || p[0] > screenW + 100 || p[1] > screenH + 40) continue;
            String text = name(l.biome()).toUpperCase(java.util.Locale.ROOT);
            // how wide the area is on screen; the name must fit well inside it, or it isn't shown (no clutter)
            double regionPx = Math.sqrt(l.area()) * pxPerBlock;
            int w = font.width(spaced(text));
            float scale = (float) Math.min(1.6, regionPx * 0.55 / Math.max(1, w));
            if (scale < 0.75f) continue;
            float tw = w * scale, th = font.lineHeight * scale;
            float[] box = {(float) p[0] - tw / 2 - 3, (float) p[1] - th / 2 - 2, (float) p[0] + tw / 2 + 3, (float) p[1] + th / 2 + 2};
            if (box[0] < 0 || box[1] < 0 || box[2] > screenW || box[3] > screenH - 22) continue;
            boolean free = true;
            for (float[] r : taken) {
                if (box[0] < r[2] && box[2] > r[0] && box[1] < r[3] && box[3] > r[1]) {
                    free = false;
                    break;
                }
            }
            if (!free) continue;
            taken.add(box);
            var pose = g.pose();
            pose.pushPose();
            pose.translate(p[0] - tw / 2, p[1] - th / 2, 0);
            pose.scale(scale, scale, 1);
            Component c = Component.literal(spaced(text)).withStyle(Style.EMPTY.withItalic(true));
            // parchment ink: warm off-white with a soft dark edge, readable on grass, sand and snow alike
            g.drawString(font, c, 1, 1, 0x99000000, false);
            g.drawString(font, c, 0, 0, 0xF0F2E6C9, false);
            pose.popPose();
            drawn++;
        }
        lastDrawn = drawn;
        return drawn;
    }

    /** Letter-spaced, like region names on a printed map. */
    private static String spaced(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0) sb.append(s.charAt(i) == ' ' ? "  " : " ");
            if (s.charAt(i) != ' ') sb.append(s.charAt(i));
        }
        return sb.toString();
    }

    /** The biome under the mouse, at the bottom middle of the world map. */
    static void drawHover(GuiGraphics g, Font font, double[] cam, double mouseWindowX, double mouseWindowY, int screenW, int screenH) {
        double[] b = WorldMapLabels.toBlock(cam, mouseWindowX, mouseWindowY);
        String id = biomeAt(b[0], b[1]);
        if (id == null) return;
        String text = name(id);
        int w = font.width(text);
        int x = screenW / 2 - w / 2, y = screenH - 34;
        g.fill(x - 4, y - 3, x + w + 4, y + font.lineHeight + 2, 0xA0000000);
        g.drawString(font, text, x, y, 0xFFF2E6C9, false);
    }
}
