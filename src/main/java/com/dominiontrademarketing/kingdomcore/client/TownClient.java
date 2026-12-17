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
    private static final int PARTY_W = 96;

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

    /** Party members' names and health bars, on the left edge, halfway down. */
    private static void renderParty(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) return;
        JsonObject state = ClientState.get();
        if (!state.has("party")) return;
        JsonArray party = state.getAsJsonArray("party");
        if (party.isEmpty()) return;
        Font font = mc.font;
        int rowH = 20;
        int x = 4;
        int y = Math.max(4, g.guiHeight() / 2 - 10);
        g.fill(x, y, x + PARTY_W, y + 12 + party.size() * rowH, 0x90000000);
        g.fill(x, y, x + PARTY_W, y + 1, 0xFF7FD4FF);
        g.drawString(font, "PARTY", x + 4, y + 3, 0xFF7FD4FF, true);
        int ry = y + 13;
        for (JsonElement e : party) {
            JsonObject m = e.getAsJsonObject();
            String name = ClientState.str(m, "name") + (ClientState.bool(m, "leader") ? " ★" : "");
            boolean offline = ClientState.bool(m, "offline");
            boolean dead = ClientState.bool(m, "dead");
            g.drawString(font, font.plainSubstrByWidth(name, PARTY_W - 8), x + 4, ry, offline ? 0xFF808080 : 0xFFFFFFFF, true);
            int barY = ry + 10;
            int barW = PARTY_W - 8;
            g.fill(x + 4, barY, x + 4 + barW, barY + 5, 0xFF301010);
            if (offline) {
                g.drawString(font, "offline", x + PARTY_W - 4 - font.width("offline"), ry, 0xFF808080, false);
            } else {
                double hp = m.has("hp") ? m.get("hp").getAsDouble() : 0;
                double max = m.has("max") ? Math.max(1, m.get("max").getAsDouble()) : 20;
                int fill = dead ? 0 : (int) Math.round(barW * Math.min(1, hp / max));
                int color = hp / max > 0.5 ? 0xFF3CC83C : hp / max > 0.25 ? 0xFFE0B040 : 0xFFE03C3C;
                g.fill(x + 4, barY, x + 4 + fill, barY + 5, color);
                String tag = dead ? "dead" : ClientState.bool(m, "away") ? "away" : (int) Math.ceil(hp) + "♥";
                g.drawString(font, tag, x + PARTY_W - 4 - font.width(tag), ry, dead ? 0xFFE03C3C : 0xFFB0B0B0, false);
            }
            ry += rowH;
        }
    }
}
