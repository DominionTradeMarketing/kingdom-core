package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.registry.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: loot beams (after Diablo and Borderlands loot). A short light beam in the rarity colour rises from
 * good loot lying on the ground, so it's easy to spot after a fight: rolled weapons from Uncommon up (green, blue,
 * purple, gold), rare and epic vanilla items (enchanted gear and books) and the rare bosses' secret items (gold).
 * Plain drops get no beam.
 */
public final class LootBeams {
    /** Draft: how far away beams show, in blocks. */
    private static final double RANGE = 48;
    private static final int GREEN = 0xFF55FF55;
    private static final int AQUA = 0xFF55FFFF;
    private static final int PURPLE = 0xFFFF55FF;
    private static final int GOLD = 0xFFFFAA00;

    private LootBeams() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(LootBeams::onRenderLevel);
    }

    /** The beam colour for a dropped stack, or 0 for no beam. */
    public static int color(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key.getNamespace().equals(KingdomCore.MODID) && ModItems.SECRETS.contains(key.getPath())) return GOLD;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd != null) {
            CompoundTag t = cd.copyTag();
            if (t.contains("kingdom_roll")) {
                return switch (t.getCompound("kingdom_roll").getString("rarity")) {
                    case "uncommon" -> GREEN;
                    case "rare" -> AQUA;
                    case "epic" -> PURPLE;
                    case "legendary" -> GOLD;
                    default -> 0;
                };
            }
        }
        Rarity r = stack.getRarity();
        if (r == Rarity.EPIC) return PURPLE;
        if (r == Rarity.RARE) return AQUA;
        return 0;
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 cam = event.getCamera().getPosition();
        var items = mc.level.getEntitiesOfClass(ItemEntity.class, new AABB(cam, cam).inflate(RANGE), e -> color(e.getItem()) != 0);
        if (items.isEmpty()) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long time = mc.level.getGameTime();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (ItemEntity e : items) {
            Vec3 at = e.getPosition(partial);
            ps.pushPose();
            // the beam is drawn centred on (0.5, 0.5) of the block it starts in
            ps.translate(at.x - cam.x - 0.5, at.y - cam.y, at.z - cam.z - 0.5);
            BeaconRenderer.renderBeaconBeam(ps, buffers, BeaconRenderer.BEAM_LOCATION, partial, 1.0f, time, 0, 3,
                    color(e.getItem()), 0.06f, 0.12f);
            ps.popPose();
        }
        buffers.endBatch();
    }
}
