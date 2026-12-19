package com.dominiontrademarketing.kingdomcore.client;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client only: bestiary (N), party (O) and town map (P) keys, and the party health list on the left of the screen. */
public final class TownClient {
    private static final String CATEGORY = "key.categories.kingdom_core";
    private static final KeyMapping BESTIARY_KEY =
            new KeyMapping("key.kingdom_core.open_bestiary", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, CATEGORY);
    private static final KeyMapping PARTY_KEY =
            new KeyMapping("key.kingdom_core.party", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, CATEGORY);
    private static final KeyMapping MAP_KEY =
            new KeyMapping("key.kingdom_core.town_map", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY);
    private static final int PARTY_W = 118;

    static boolean isMapKey(int key, int scan) {
        return MAP_KEY.matches(key, scan);
    }

    private TownClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(TownClient::onRegisterKeys);
        modBus.addListener(TownClient::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(TownClient::onClientTick);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(BESTIARY_KEY);
        event.register(PARTY_KEY);
        event.register(MAP_KEY);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "party"), TownClient::renderParty);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (BESTIARY_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom bestiary");
        }
        while (MAP_KEY.consumeClick()) {
            if (mc.screen == null) TownMapScreen.open();
        }
        while (PARTY_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom party");
        }
    }

    /**
     * Party frames on the left edge, halfway down, in the shared HUD style (see {@link HudStyle}): like the unit frames
     * of WoW or FFXIV, each member is a face, a name cut to fit, their level, and a small copy of our painted health
     * bar with the number inside it. Play test 2026-12-17: long names ran into the health number and the box didn't
     * match the rest of the HUD.
     */
    private static void renderParty(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) return;
        JsonObject state = ClientState.get();
        if (!state.has("party")) return;
        JsonArray party = state.getAsJsonArray("party");
        if (party.isEmpty()) return;
        Font font = mc.font;
        int rowH = 26;
        int x = 6;
        int h = 13 + party.size() * rowH;
        int y = Math.max(6, g.guiHeight() / 2 - h / 2);
        HudStyle.plate(g, x, y, PARTY_W, h);
        HudArt.icon(g, "party", x + 3, y + 2, 9);
        HudStyle.header(g, font, "Party", x + 14, y + 3, x + PARTY_W - 4);
        int ry = y + 14;
        for (JsonElement e : party) {
            JsonObject m = e.getAsJsonObject();
            member(g, mc, font, m, x + 3, ry, PARTY_W - 6);
            ry += rowH;
        }
    }

    private static void member(GuiGraphics g, Minecraft mc, Font font, JsonObject m, int x, int y, int w) {
        String name = ClientState.str(m, "name");
        boolean offline = ClientState.bool(m, "offline");
        boolean dead = ClientState.bool(m, "dead");
        boolean away = ClientState.bool(m, "away");
        boolean leader = ClientState.bool(m, "leader");
        int lv = ClientState.integer(m, "lv");
        boolean companion = ClientState.bool(m, "companion");

        // face: their skin's head, framed like an item slot; greyed when offline
        Panels.slot(g, x + 1, y + 1, 20, offline ? 0xFF3A3842 : HudStyle.TRIM, 0xFF101018);
        var info = companion || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(name);
        if (companion) g.renderItem(ClientState.icon(ClientState.str(m, "icon")), x + 3, y + 3);
        else if (info != null) net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, info.getSkin(), x + 3, y + 3, 16);
        else g.renderItem(ClientState.icon("minecraft:player_head"), x + 3, y + 3);
        // their clan's crest, small, on the corner of the face
        if (!companion) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 150);
            Crest.draw(g, Crest.of(name), x + 13, y + 13, 10);
            g.pose().popPose();
        }
        if (offline || dead) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.fill(x + 1, y + 1, x + 21, y + 21, 0xA0101018);
            if (dead) HudArt.icon(g, "skull", x + 5, y + 5, 12);
            g.pose().popPose();
        }

        // name line: crown for the leader, name cut to fit, level on the right
        int tx = x + 25;
        int right = x + w;
        // a companion shows what it's doing ("Healing you", "Taunting 3") where a player shows their level
        String lvText = companion ? HudStyle.fit(font, ClientState.str(m, "status"), right - tx - font.width(name) - 4) : lv > 0 ? "Lv " + lv : "";
        int nameW = right - tx - (lvText.isEmpty() ? 0 : font.width(lvText) + 4);
        int nx = tx;
        if (leader) {
            HudArt.icon(g, "crown", tx, y + 1, 8);
            nx += 10;
            nameW -= 10;
        }
        g.drawString(font, HudStyle.fit(font, name, nameW), nx, y + 1, offline ? HudStyle.MUTED : HudStyle.TEXT, true);
        if (!lvText.isEmpty()) g.drawString(font, lvText, right - font.width(lvText), y + 1, companion ? 0xFF8FE39A : HudStyle.GOLD, true);

        // health: the painted bar, small, with the number (or state) inside
        int bw = right - tx;
        int bh = 11;
        int by = y + 11;
        HudArt.draw(g, "health_empty", tx, by, bw, bh, 192, 36);
        String inBar;
        int inColor = HudStyle.TEXT;
        if (offline) {
            inBar = "Offline";
            inColor = HudStyle.MUTED;
        } else if (dead) {
            inBar = "Down";
            inColor = 0xFFFF7070;
        } else {
            double hp = m.has("hp") ? m.get("hp").getAsDouble() : 0;
            double max = m.has("max") ? Math.max(1, m.get("max").getAsDouble()) : 20;
            float f = com.dominiontrademarketing.kingdomcore.rules.HealthText.fill(hp, max);
            if (f < 0.3f) HudArt.tint(1f, 0.55f, 0.45f, 1f);
            HudArt.part(g, "health_full", tx, by, bw, bh, 192, 36, f <= 0 ? 0 : 0.141f + f * (0.958f - 0.141f));
            HudArt.tint(1f, 1f, 1f, 1f);
            inBar = away ? "Elsewhere" : com.dominiontrademarketing.kingdomcore.rules.HealthText.of(hp, max);
            if (away) inColor = HudStyle.MUTED;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 50);
        int textX = tx + Math.round(bw * 0.958f) - 2 - font.width(inBar);
        HudStyle.outlined(g, font, inBar, Math.max(tx + Math.round(bw * 0.16f), textX), by + 2, inColor);
        g.pose().popPose();
    }
}
