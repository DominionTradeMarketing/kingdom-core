package com.dominiontrademarketing.kingdomcore.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: opens the Fast Travel map. Alt+M by default (M alone is Xaero's world map; every plain letter is
 * already taken by Minecraft, Kingdom Core or Xaero's). Xaero's world map also gets a "Fast Travel" button.
 */
public final class TravelClient {
    public static final KeyMapping TRAVEL_KEY = new KeyMapping("key.kingdom_core.fast_travel", KeyConflictContext.IN_GAME,
            KeyModifier.ALT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.categories.kingdom_core");

    private TravelClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(TravelClient::onRegisterKeys);
        NeoForge.EVENT_BUS.addListener(TravelClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelClient::onScreenInit);
    }

    /** The key players press for fast travel, like "Alt + M". */
    public static String keyName() {
        return TRAVEL_KEY.getTranslatedKeyMessage().getString();
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(TRAVEL_KEY);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (TRAVEL_KEY.consumeClick()) {
            if (mc.screen == null) open();
        }
    }

    /** Asks the server for the Fast Travel map (it sends the points this player has unlocked). */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.sendCommand("kingdom travel");
    }

    /** True for Xaero's full-screen world map (xaero.map.gui.GuiMap). Matched by name, so Xaero's isn't needed to build. */
    public static boolean isXaeroWorldMap(Screen screen) {
        String name = screen.getClass().getName();
        return name.startsWith("xaero.map.") && screen.getClass().getSimpleName().equals("GuiMap");
    }

    /** Adds a "Fast Travel" button to the bottom-left corner of Xaero's world map. */
    private static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!isXaeroWorldMap(screen)) return;
        int w = 76;
        event.addListener(Button.builder(Component.literal("Fast Travel"), b -> {
            Minecraft.getInstance().setScreen(null);
            open();
        }).bounds(6, screen.height - 26, w, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Travel to the town, your kingdom or a boss gate you've found (" + keyName() + ")")))
                .build());
    }
}
