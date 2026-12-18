package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashSet;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * A yellow "!" over the head of every creature this player's quests still need (play test 2026-12-17: "enemies
 * relevant to quests should have a yellow indicator above them"), like the quest-target markers of WoW or Guild
 * Wars 2. The server lists the prey near this player in the HUD sync (quest/QuestHunt); only this player sees them,
 * through leaves and walls, gently bobbing. HUD art, so shader packs can't smear it.
 */
public final class QuestMarkers {
    private static JsonObject seenState;
    private static Set<Integer> prey = Set.of();
    /** Markers drawn so far, for the agent play test. */
    private static int drawn = 0;

    private QuestMarkers() {}

    static void init(IEventBus modBus) {
        modBus.addListener(QuestMarkers::onRegisterGuiLayers);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "quest_markers"), QuestMarkers::render);
    }

    public static int drawn() {
        return drawn;
    }

    /** The prey ids from the latest sync (re-read only when a new sync arrives). */
    static Set<Integer> prey() {
        JsonObject state = ClientState.get();
        if (state != seenState) {
            seenState = state;
            Set<Integer> ids = new HashSet<>();
            if (state != null && state.has("prey") && state.get("prey").isJsonArray()) {
                for (JsonElement e : state.getAsJsonArray("prey")) ids.add(e.getAsInt());
            }
            prey = ids;
        }
        return prey;
    }

    /**
     * HUD art over each prey's head (client/WorldToScreen), so shader packs can't smear it: a bobbing yellow "!" with a
     * dark rim, above the name plate when you're looking at that enemy.
     */
    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        Set<Integer> ids = prey();
        if (ids.isEmpty()) return;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        Font font = mc.font;
        for (int id : ids) {
            if (!(mc.level.getEntity(id) instanceof LivingEntity e) || !e.isAlive()) continue;
            Vec3 head = e.getPosition(partial).add(0, e.getBbHeight() + 0.3, 0);
            float[] at = WorldToScreen.project(head, g.guiWidth(), g.guiHeight());
            if (at == null || !TargetPlate.onScreen(at, g.guiWidth(), g.guiHeight())) continue;
            float t = (e.tickCount + partial) / 20f;
            int bob = Math.round((float) Math.sin(t * 3.0) * 1.5f);
            int plateTop = TargetPlate.plateTop(e);
            int bottom = plateTop >= 0 ? plateTop - 4 : Math.round(at[1]) - 4;
            // 2x "!" (16 px tall), centred over the head
            int cx = Math.round(at[0]);
            int y = bottom - 16 + bob;
            if (cx < 0 || cx > g.guiWidth() || y < -16 || y > g.guiHeight()) continue;
            g.pose().pushPose();
            g.pose().translate(cx, y, 0);
            g.pose().scale(2f, 2f, 1f);
            HudStyle.outlined(g, font, "!", -font.width("!") / 2, 0, 0xFFFFD84A);
            g.pose().popPose();
            drawn++;
        }
    }
}
