package com.dominiontrademarketing.kingdomcore.client;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.mount.Mounts;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: mount keys and the mount renderer. Whistle is Alt+R and the Mount Journal Ctrl+R by default: every plain
 * letter is already taken by Minecraft, Kingdom Core or Xaero's maps (same reason fast travel is Alt+M). Both sit on R
 * because plain R (turn blueprint) does nothing unless you hold a blueprint, so a key that also fires it is harmless.
 */
public final class MountClient {
    public static final KeyMapping WHISTLE_KEY = new KeyMapping("key.kingdom_core.mount_whistle", KeyConflictContext.IN_GAME,
            KeyModifier.ALT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.kingdom_core");
    public static final KeyMapping JOURNAL_KEY = new KeyMapping("key.kingdom_core.mount_journal", KeyConflictContext.IN_GAME,
            KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.kingdom_core");

    private MountClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(MountClient::onRegisterKeys);
        modBus.addListener(MountClient::onRegisterRenderers);
        NeoForge.EVENT_BUS.addListener(MountClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(MountClient::onCameraDistance);
        com.dominiontrademarketing.kingdomcore.mount.MountEntity.climbKey = () -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.screen == null && mc.options.keyJump.isDown();
        };
    }

    /** Extra third-person camera distance while riding, eased in and out (blocks). */
    private static float rideCamExtra;
    private static long rideCamNanos;

    /**
     * Third person on a mount: the camera pulls back by about the mount's size (RPGs do the same), so the rider and
     * the mount no longer fill the bottom of the screen and you see where you're going. Eases over about half a second.
     */
    private static void onCameraDistance(net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent event) {
        Minecraft mc = Minecraft.getInstance();
        float target = 0;
        if (mc.player != null && mc.player.getVehicle() instanceof com.dominiontrademarketing.kingdomcore.mount.MountEntity m)
            target = Math.min(3.5f, m.getBbHeight() * 0.9f + m.getBbWidth() * 0.6f);
        long now = System.nanoTime();
        float dt = rideCamNanos == 0 ? 1f : Math.min(1f, (now - rideCamNanos) / 1e9f);
        rideCamNanos = now;
        rideCamExtra += (target - rideCamExtra) * Math.min(1f, dt * 6f);
        event.setDistance(event.getDistance() + rideCamExtra);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(WHISTLE_KEY);
        event.register(JOURNAL_KEY);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Mounts.HORSE.get(), MountRenderer::new);
        Mounts.GEO.forEach((model, type) -> event.registerEntityRenderer(type.get(), c -> new GeoMountRenderer(c, model, 0.8f)));
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (WHISTLE_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom mount whistle");
        }
        while (JOURNAL_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom mount journal");
        }
    }
}
