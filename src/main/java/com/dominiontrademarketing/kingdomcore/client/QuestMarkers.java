package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashSet;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A yellow "!" over the head of every creature this player's quests still need (play test 2026-12-17: "enemies
 * relevant to quests should have a yellow indicator above them"), like the quest-target markers of WoW or Guild
 * Wars 2. The server lists the prey near this player in the HUD sync (quest/QuestHunt); only this player sees them,
 * through leaves and walls, gently bobbing.
 */
public final class QuestMarkers {
    private static JsonObject seenState;
    private static Set<Integer> prey = Set.of();
    /** Markers drawn so far, for the agent play test. */
    private static int drawn = 0;

    private QuestMarkers() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(QuestMarkers::onRenderLiving);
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

    private static void onRenderLiving(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity e = event.getEntity();
        if (!e.isAlive() || !prey().contains(e.getId())) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PoseStack ps = event.getPoseStack();
        float t = (e.tickCount + event.getPartialTick()) / 20f;
        float bob = (float) Math.sin(t * 3.0) * 0.08f;
        ps.pushPose();
        // above the enemy name + health plate (PR 120, client/TargetPlate draws at +0.55 to +0.9)
        ps.translate(0, e.getBbHeight() + 1.25 + bob, 0);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        ps.scale(0.06f, -0.06f, 0.06f);
        String mark = "!";
        float x = -font.width(mark) / 2f;
        // dark outline first, then the yellow mark, both drawn through walls so prey is easy to find
        for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
            font.drawInBatch(mark, x + d[0] * 0.6f, d[1] * 0.6f, 0xFF3A2A00, false, ps.last().pose(), event.getMultiBufferSource(),
                    Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
        }
        font.drawInBatch(mark, x, 0, 0xFFFFD84A, false, ps.last().pose(), event.getMultiBufferSource(),
                Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
        ps.popPose();
        drawn++;
    }
}
