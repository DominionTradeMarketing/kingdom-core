package com.dominiontrademarketing.kingdomcore.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;

/**
 * Client only: a small chip at the top of the screen while underground (world/Depths). First line: the layer and its
 * enemy tier ("The Hollows  Tier 2 · Lv 10+", red when the depth makes it a tier harder). Second line: an arrow and
 * "Way out 64 m · 18 up" along the player's own trail, or "/hub takes you to town" when there is no trail (teleported
 * in). Under the boss bars, hidden while a reward or raid banner is up (they use the same spot). 1x font, design
 * system colours (gold title, blue for where to go, red for danger).
 */
public final class DepthHud {
    private static final int GOLD = 0xFFFFD84A, MUTED = 0xFFBDB5A8, WHERE = 0xFF8CC8FF, DANGER = 0xFFFF7A6A;

    private static JsonObject state = new JsonObject();
    private static int bossBottom;
    private static long bossFrameAt;
    /** The last way-out line drawn (the play test reads it). */
    public static String lastLine = "";

    private DepthHud() {}

    public static void receive(String json) {
        try {
            state = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            state = new JsonObject();
        }
    }

    public static void clear() {
        state = new JsonObject();
        lastLine = "";
    }

    /** The layer id the server last sent ("" on the surface). */
    public static String layer() {
        return ClientState.str(state, "layer");
    }

    public static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        bossBottom = Math.max(event.getY() + event.getIncrement(), bossBottom);
        bossFrameAt = System.nanoTime();
    }

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        int top = System.nanoTime() - bossFrameAt < 200_000_000L ? bossBottom + 4 : 6;
        bossBottom = 0;
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || !state.has("layer")) return;
        if (RewardToasts.showing() || RaidBanner.showing()) return;
        Font font = mc.font;
        String name = ClientState.str(state, "name");
        int tier = ClientState.integer(state, "tier");
        boolean deep = ClientState.bool(state, "deep");
        String tierText = tier > 0 ? "Tier " + tier + (state.has("lv") ? " · Lv " + ClientState.integer(state, "lv") + "+" : "") : "Safe";

        String way;
        float rel = 0;
        boolean arrow = false;
        if (state.has("next")) {
            JsonArray n = state.getAsJsonArray("next");
            Vec3 me = mc.player.position();
            double dx = n.get(0).getAsDouble() - me.x, dz = n.get(2).getAsDouble() - me.z, dy = n.get(1).getAsDouble() - me.y;
            int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz)) + ClientState.integer(state, "rest");
            int up = ClientState.integer(state, "exitY") - mc.player.getBlockY();
            if (dist < 8) {
                way = "The way out is right here";
            } else {
                way = "Way out " + dist + " m" + (up >= 3 ? " · " + up + " up" : "");
                rel = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYRot());
                arrow = true;
            }
        } else {
            way = "Lost? /hub takes you to town";
        }
        lastLine = way;

        int w1 = font.width(name) + 8 + font.width(tierText);
        int w2 = font.width(way) + (arrow ? 12 : 0);
        int w = Math.max(w1, w2) + 10;
        int x = (g.guiWidth() - w) / 2;
        int h = 24;
        g.pose().pushPose();
        g.pose().translate(0, 0, 150);
        HudStyle.plate(g, x, top, w, h);
        g.drawString(font, name, x + 5, top + 3, GOLD, true);
        g.drawString(font, tierText, x + w - 5 - font.width(tierText), top + 3, deep ? DANGER : MUTED, true);
        if (arrow) {
            HudLayer.drawArrow(g, x + 9, top + 17, rel, WHERE);
            g.drawString(font, way, x + 17, top + 13, WHERE, true);
        } else {
            g.drawString(font, way, x + 5, top + 13, state.has("next") ? WHERE : MUTED, true);
        }
        g.pose().popPose();
    }
}
