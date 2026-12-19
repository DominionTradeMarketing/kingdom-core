package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * A class's stats on the Class Master screen: one summary line, then strengths (green, left) beside weaknesses (red,
 * right). The lines come from the server (skills/ClassStatHooks.json), so the client never does the maths.
 */
final class ClassStatsView {
    private ClassStatsView() {}

    static final int GOOD = 0xFF6FDC6F;
    static final int BAD = 0xFFFF7A6A;
    private static final int ROW = 10;

    private static List<String> lines(JsonObject cls, boolean good) {
        List<String> out = new ArrayList<>();
        if (cls == null || !cls.has("stats")) return out;
        JsonObject stats = cls.getAsJsonObject("stats");
        if (!stats.has("lines")) return out;
        for (JsonElement e : stats.getAsJsonArray("lines")) {
            JsonObject o = e.getAsJsonObject();
            if (ClientState.bool(o, "good") == good) out.add(ClientState.str(o, "text"));
        }
        return out;
    }

    private static String summary(JsonObject cls) {
        return cls != null && cls.has("stats") ? ClientState.str(cls.getAsJsonObject("stats"), "summary") : "";
    }

    static boolean has(JsonObject cls) {
        return !lines(cls, true).isEmpty() || !lines(cls, false).isEmpty();
    }

    /** Draws from {@code y} down and never below {@code maxY}. Returns the y under the last row. */
    static int draw(GuiGraphics g, Font font, JsonObject cls, int x, int y, int w, int maxY) {
        if (!has(cls)) return y;
        String summary = summary(cls);
        if (!summary.isEmpty() && y + ROW <= maxY) {
            g.drawString(font, Panels.fit(font, summary, w), x, y, 0xFFE8E8E8, false);
            y += ROW + 2;
        }
        int col = w / 2;
        List<String> good = lines(cls, true), bad = lines(cls, false);
        for (int i = 0; i < Math.max(good.size(), bad.size()) && y + ROW <= maxY; i++) {
            if (i < good.size()) row(g, font, good.get(i), x, y, col - 6, GOOD);
            if (i < bad.size()) row(g, font, bad.get(i), x + col, y, col - 6, BAD);
            y += ROW;
        }
        return y;
    }

    private static void row(GuiGraphics g, Font font, String text, int x, int y, int w, int color) {
        g.fill(x, y + 2, x + 3, y + 5, color);
        g.drawString(font, Panels.fit(font, text, w - 6), x + 6, y, color, false);
    }

    /** The same as a tooltip, for hovering the class name. */
    static List<Component> tooltip(JsonObject cls) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal("§6" + ClientState.str(cls, "name") + " stats"));
        if (!summary(cls).isEmpty()) out.add(Component.literal("§7" + summary(cls)));
        for (String s : lines(cls, true)) out.add(Component.literal("§a" + s));
        for (String s : lines(cls, false)) out.add(Component.literal("§c" + s));
        return out;
    }

    /** Layout check: lines that would be cut off in a column {@code w / 2} wide. */
    static List<String> problems(Font font, JsonObject cls, int w) {
        List<String> out = new ArrayList<>();
        String name = ClientState.str(cls, "name");
        if (!has(cls)) out.add(name + " shows no class stats");
        if (font.width(summary(cls)) > w) out.add(name + " stats summary is cut off (" + font.width(summary(cls)) + " > " + w + " px)");
        for (boolean good : new boolean[] {true, false}) {
            for (String s : lines(cls, good)) {
                if (font.width(s) > w / 2 - 12) out.add(name + " stat line '" + s + "' is cut off");
            }
        }
        return out;
    }
}
