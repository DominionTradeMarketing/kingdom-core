package com.dominiontrademarketing.kingdomcore.client;

import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.network.KingdomActionPayload;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client only: keybinds, the HUD, screens and the NPC/companion renderer. */
public final class KingdomClient {
    private static final String CATEGORY = "key.categories.kingdom_core";

    /** Ability keys Z, X, C, V and companion key G. Players can change them in Controls. */
    private static final List<KeyMapping> ACTION_KEYS = List.of(
            new KeyMapping("key.kingdom_core.ability_1", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_3", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY),
            new KeyMapping("key.kingdom_core.ability_4", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY),
            new KeyMapping("key.kingdom_core.companion", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
    private static final KeyMapping SKILLS_KEY =
            new KeyMapping("key.kingdom_core.skills", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
    private static final KeyMapping QUESTS_KEY =
            new KeyMapping("key.kingdom_core.quests", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY);
    private static final KeyMapping CURSE_KEY =
            new KeyMapping("key.kingdom_core.curse", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Y, CATEGORY);
    private static final KeyMapping POUCH_KEY =
            // Alt+P: plain P is the town map (TownClient), and every other plain letter is taken
            new KeyMapping("key.kingdom_core.pouch", net.neoforged.neoforge.client.settings.KeyConflictContext.IN_GAME,
                    net.neoforged.neoforge.client.settings.KeyModifier.ALT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY);
    private static final KeyMapping GUIDE_KEY =
            new KeyMapping("key.kingdom_core.guide", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY);

    private KingdomClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(KingdomClient::onRegisterKeys);
        modBus.addListener(KingdomClient::onRegisterRenderers);
        modBus.addListener(KingdomClient::onRegisterGuiLayers);
        TownClient.init(modBus);
        VitalsHud.init(modBus);
        TravelClient.init(modBus);
        KingdomMenu.init(modBus);
        com.dominiontrademarketing.kingdomcore.client.map.MapLandmarks.init(modBus);
        KingdomPreview.init(modBus);
        LootBeams.init();
        NeoForge.EVENT_BUS.addListener(KingdomClient::onScreenInit);
        com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo.clientIsArcher =
                p -> p == net.minecraft.client.Minecraft.getInstance().player && com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo.ARCHER.equals(ClientState.classId());
        LayoutTest.register();
        PlaytestClient.register();
        NeoForge.EVENT_BUS.addListener(KingdomClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(KingdomClient::onLoggingOut);
    }

    /** The key currently bound to skill slot {@code slot} (0 to 3), like "Z". */
    public static String keyName(int slot) {
        return ACTION_KEYS.get(slot).getTranslatedKeyMessage().getString();
    }

    /** The key that opens the Kingdom menu, like "`". */
    public static String menuKeyName() {
        return KingdomMenu.keyName();
    }

    /** The key bound to the quest log, like "J". */
    public static String questKeyName() {
        return QUESTS_KEY.getTranslatedKeyMessage().getString();
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        ACTION_KEYS.forEach(event::register);
        event.register(SKILLS_KEY);
        event.register(CURSE_KEY);
        event.register(QUESTS_KEY);
        event.register(GUIDE_KEY);
        event.register(POUCH_KEY);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.COMPANION.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEntities.NPC.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEntities.GUARDIAN.get(), GuardianRenderer::new);
        event.registerEntityRenderer(ModEntities.RAID_CAPTAIN.get(), CaptainRenderer::new);
        event.registerEntityRenderer(ModEntities.ROOST_BEAST.get(), BeastRenderer::new);
        event.registerEntityRenderer(ModEntities.RAID_TROOPER.get(), SkinnedHumanoidRenderer::new);
        EnemyRenderers.register(event);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "hud"), HudLayer::render);
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientState.clear();
        KingdomPreview.clear();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        VeilstepDash.tick(mc);
        for (int i = 0; i < ACTION_KEYS.size(); i++) {
            while (ACTION_KEYS.get(i).consumeClick()) {
                PacketDistributor.sendToServer(new KingdomActionPayload(i, moveInput(mc)));
            }
        }
        while (CURSE_KEY.consumeClick()) {
            PacketDistributor.sendToServer(new KingdomActionPayload(KingdomActionPayload.CURSE));
        }
        while (SKILLS_KEY.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new SkillScreen(false));
        }
        while (QUESTS_KEY.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new QuestLogScreen());
        }
        while (POUCH_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom pouch");
        }
        while (GUIDE_KEY.consumeClick()) {
            if (mc.screen == null) mc.player.connection.sendCommand("kingdom guide");
        }
    }

    /** The key bound to the loot pouch, like "Alt + P". */
    public static String pouchKeyName() {
        return POUCH_KEY.getTranslatedKeyMessage().getString();
    }

    /** A Pouch button on the inventory screen, top right of the panel (it follows the panel when the recipe book opens). */
    private static void onScreenInit(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen inv)) return;
        net.minecraft.client.gui.components.Button b = new net.minecraft.client.gui.components.Button(0, 0, 44, 14,
                net.minecraft.network.chat.Component.literal("Pouch"), btn -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) mc.player.connection.sendCommand("kingdom pouch");
                }, java.util.function.Supplier::get) {
            @Override
            protected void renderWidget(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                setX(inv.getGuiLeft() + inv.getXSize() - 44);
                setY(inv.getGuiTop() - 15);
                super.renderWidget(g, mouseX, mouseY, partialTick);
            }
        };
        b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(net.minecraft.network.chat.Component.literal(
                "Open your loot pouch (" + pouchKeyName() + "): mob drops, ores and boss materials")));
        event.addListener(b);
    }

    /** The movement keys held right now, for dodges that go the way the player steers. */
    private static int moveInput(Minecraft mc) {
        int in = 0;
        if (mc.options.keyUp.isDown()) in |= KingdomActionPayload.FORWARD;
        if (mc.options.keyDown.isDown()) in |= KingdomActionPayload.BACK;
        if (mc.options.keyLeft.isDown()) in |= KingdomActionPayload.LEFT;
        if (mc.options.keyRight.isDown()) in |= KingdomActionPayload.RIGHT;
        return in;
    }
}
