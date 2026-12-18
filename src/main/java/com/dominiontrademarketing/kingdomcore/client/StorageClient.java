package com.dominiontrademarketing.kingdomcore.client;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;

/**
 * Client only: the ways into the Vault. Its own key (Alt+V by default) and a "Vault" button just below the survival
 * inventory on the left (the pouch's Stash button is on the right). The Vault's header then leads to the pouch and
 * the clan storage. Kept apart from KingdomMenu and KingdomClient so it doesn't clash with other work on those.
 */
public final class StorageClient {
    private StorageClient() {}

    // Alt+V: plain V is skill 4, and every other plain letter is taken
    static final KeyMapping VAULT_KEY = new KeyMapping("key.kingdom_core.vault", KeyConflictContext.IN_GAME, KeyModifier.ALT,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories.kingdom_core");

    /** The key bound to the Vault, like "Alt + V". */
    public static String keyName() {
        return VAULT_KEY.getTranslatedKeyMessage().getString();
    }

    @EventBusSubscriber(modid = KingdomCore.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(VAULT_KEY);
        }
    }

    @EventBusSubscriber(modid = KingdomCore.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
    public static final class GameEvents {
        private GameEvents() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            while (VAULT_KEY.consumeClick()) {
                if (mc.player != null && mc.screen == null) mc.player.connection.sendCommand("kingdom vault");
            }
        }

        /** The Vault button below the inventory panel, on the left. It follows the panel when the recipe book slides it. */
        @SubscribeEvent
        public static void onScreenInit(ScreenEvent.Init.Post event) {
            if (!(event.getScreen() instanceof InventoryScreen inv)) return;
            int w = 44;
            Button b = new Button(0, 0, w, 14, Component.literal("Vault"), btn -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) mc.player.connection.sendCommand("kingdom vault");
            }, java.util.function.Supplier::get) {
                @Override
                protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                    setX(inv.getGuiLeft());
                    setY(inv.getGuiTop() + inv.getYSize() + 2);
                    super.renderWidget(g, mouseX, mouseY, partialTick);
                }
            };
            b.setX(inv.getGuiLeft());
            b.setY(inv.getGuiTop() + inv.getYSize() + 2);
            b.setTooltip(Tooltip.create(Component.literal("Your Vault: store gear, compare it with what you wear, and reach the "
                    + "clan storage (" + keyName() + "). Not in a fight.")));
            event.addListener(b);
        }
    }
}
