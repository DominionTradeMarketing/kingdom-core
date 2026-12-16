package com.dominiontrademarketing.kingdomcore.client;

import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.network.KingdomActionPayload;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client only: keybinds and the companion renderer. */
public final class KingdomClient {
    private static final String CATEGORY = "key.categories.kingdom_core";

    /** Ability keys Z, X, C, V and companion key G. Players can change them in Controls. */
    private static final List<KeyMapping> KEYS = List.of(
            new KeyMapping("key.kingdom_core.ability_1", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_3", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_4", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY),
            new KeyMapping("key.kingdom_core.companion", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));

    private KingdomClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(KingdomClient::onRegisterKeys);
        modBus.addListener(KingdomClient::onRegisterRenderers);
        NeoForge.EVENT_BUS.addListener(KingdomClient::onClientTick);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        KEYS.forEach(event::register);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.COMPANION.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEntities.NPC.get(), SkinnedHumanoidRenderer::new);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        for (int i = 0; i < KEYS.size(); i++) {
            while (KEYS.get(i).consumeClick()) {
                PacketDistributor.sendToServer(new KingdomActionPayload(i));
            }
        }
    }
}
