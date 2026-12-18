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
        NeoForge.EVENT_BUS.addListener(MountClient::onRenderGui);
        com.dominiontrademarketing.kingdomcore.mount.MountEntity.climbKey = () -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.screen == null && mc.options.keyJump.isDown();
        };
    }

    /** Wing stamina for flying mounts: a small bar above the hotbar while it isn't full (or while airborne). */
    private static void onRenderGui(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        if (!(mc.player.getVehicle() instanceof com.dominiontrademarketing.kingdomcore.mount.MountEntity m) || !m.flies()) return;
        int max = m.maxWingStamina();
        float left = m.wingStamina < 0 ? max : m.wingStamina;
        if (left >= max && m.onGround()) return;
        var g = event.getGuiGraphics();
        Nav.pushBottom(g); // grows with the hotbar and bars it sits above
        int w = 90, x = (g.guiWidth() - w) / 2, y = g.guiHeight() - 52;
        int fill = Math.round(w * Math.max(0, left) / Math.max(1f, max));
        g.fill(x - 1, y - 1, x + w + 1, y + 4, 0xAA000000);
        g.fill(x, y, x + fill, y + 3, left <= max * 0.2f ? 0xFFE04030 : 0xFFF0A030);
        String label = left <= 0 ? "Wings tired: gliding" : "Wings";
        g.drawString(mc.font, label, (g.guiWidth() - mc.font.width(label)) / 2, y - 10, 0xFFF0E0C0, true);        g.pose().popPose();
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
