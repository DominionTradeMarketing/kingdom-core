package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * The Kingdom Heart's crystal: a glowing heart (art kingdoms/concept/42) floating over the Heart block, in the Keep's
 * theme. It is only a picture (an item display with no hitbox): it can't be hit, picked up or pushed.
 */
public final class HeartCrystals {
    public static final String TAG = "kingdom_core_heart";
    private static final String LOOK = "kingdom_core_heart_look_";

    private HeartCrystals() {}

    /** The theme the crystal shows: the Keep's, else the clan's first theme, else Stone. */
    public static String theme(Clan clan) {
        Clan.PlacedModule keep = clan.firstOf("keep");
        if (keep != null) return keep.theme;
        return clan.themes.isEmpty() ? "stone" : clan.themes.iterator().next();
    }

    public static void tick(MinecraftServer server) {
        long t = server.getTickCount();
        if (t % 40 != 7) return;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (clan.heart == null || !clan.heartDim.equals(Level.OVERWORLD.location().toString())) continue;
            if (!level.isLoaded(clan.heart) || !level.areEntitiesLoaded(ChunkPos.asLong(clan.heart))) continue;
            Entity crystal = ensure(level, clan);
            if (crystal != null && t % 80 == 7) {
                level.sendParticles(ParticleTypes.END_ROD, crystal.getX(), crystal.getY(), crystal.getZ(), 2, 0.3, 0.3, 0.3, 0.01);
            }
        }
    }

    static List<Display.ItemDisplay> near(ServerLevel level, BlockPos heart) {
        return level.getEntitiesOfClass(Display.ItemDisplay.class, new AABB(heart).inflate(1.5, 3, 1.5), e -> e.getTags().contains(TAG));
    }

    /** Puts up (or re-dresses) the clan's crystal. Returns it, or null when it couldn't join the world. */
    @Nullable
    public static Entity ensure(ServerLevel level, Clan clan) {
        if (clan.heart == null) return null;
        String theme = theme(clan);
        Entity keep = null;
        for (Display.ItemDisplay d : near(level, clan.heart)) {
            if (keep == null && d.getTags().contains(LOOK + theme)) keep = d;
            else d.discard();
        }
        if (keep != null) return keep;
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:item_display");
        ItemStack stack = new ItemStack(KingdomItems.KINGDOM_HEART.get());
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(KingdomItems.look(theme)));
        tag.put("item", stack.save(level.registryAccess()));
        tag.putString("billboard", "vertical");
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        tag.put("brightness", light);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(TAG));
        tags.add(StringTag.valueOf(LOOK + theme));
        tag.put("Tags", tags);
        BlockPos h = clan.heart;
        Entity e = EntityType.loadEntityRecursive(tag, level, made -> {
            made.moveTo(h.getX() + 0.5, h.getY() + 1.6, h.getZ() + 0.5, 0f, 0f);
            return made;
        });
        if (e == null) return null;
        level.addFreshEntity(e);
        return level.getEntity(e.getUUID()) != null ? e : null;
    }

    /** Takes the crystal down (the Heart was picked up). */
    public static void remove(ServerLevel level, BlockPos heart) {
        near(level, heart).forEach(Entity::discard);
    }

    /** A crystal whose Heart is gone (picked up while its chunk was away) fades as it loads. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.getEntity().getTags().contains(TAG)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity e = event.getEntity();
        for (Clan clan : KingdomData.get(level.getServer()).clans().values()) {
            if (clan.heart != null && level.dimension().location().toString().equals(clan.heartDim)
                    && Math.abs(clan.heart.getX() + 0.5 - e.getX()) < 1.6 && Math.abs(clan.heart.getZ() + 0.5 - e.getZ()) < 1.6
                    && Math.abs(clan.heart.getY() - e.getY()) < 4) return;
        }
        event.setCanceled(true);
    }
}
