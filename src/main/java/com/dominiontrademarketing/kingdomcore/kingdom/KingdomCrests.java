package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * The clan's crest out in the world (play test 2026-12-18: "I love the crests... make it shown more"): a crest
 * banner over the outside of every gate of the wall ring and over the Keep's door, like a guild's emblem on its hall
 * in other RPGs. Each is only a picture (an item display with no hitbox), put up and kept right by a slow tick:
 * a new crest, a rebuilt ring or a grown Keep swaps them within a few seconds.
 */
public final class KingdomCrests {
    public static final String TAG = "kingdom_core_crest";
    private static final String LOOK = "kingdom_core_crest_look_";

    private KingdomCrests() {}

    /** Where a crest hangs: its middle, the way it faces (0 south, 90 west, 180 north, 270 east) and how big it is. */
    public record Spot(double x, double y, double z, float yaw, float scale) {
        boolean at(Entity e) {
            return Math.abs(e.getX() - x) < 0.3 && Math.abs(e.getY() - y) < 0.3 && Math.abs(e.getZ() - z) < 0.3;
        }
    }

    /** A point of a module's blueprint (blocks, with fractions) in the world, for a turned module. */
    private static double[] toWorld(ModuleDefinition def, Clan.PlacedModule m, double x, double z) {
        int sx = def.sizeX(), sz = def.sizeZ();
        double[] o = switch (m.rot & 3) {
            case 1 -> new double[] {sz - z, x};
            case 2 -> new double[] {sx - x, sz - z};
            case 3 -> new double[] {z, sx - x};
            default -> new double[] {x, z};
        };
        return new double[] {m.origin.getX() + o[0], m.origin.getZ() + o[1]};
    }

    /** Every place the clan's crest hangs right now: none before a crest is picked. */
    public static List<Spot> spots(Clan clan) {
        List<Spot> out = new ArrayList<>();
        if (clan.crest.isEmpty() || clan.heart == null) return out;
        // over each gate's arch, on the outside of the wall
        if (clan.wallTier == clan.tier) {
            for (Clan.PlacedModule m : clan.walls) {
                if (!m.module.equals("gatehouse") || m.blueprint == 0) continue;
                ModuleDefinition def = Definitions.modules().get(m.module);
                if (def == null) continue;
                double[] p = toWorld(def, m, def.sizeX() / 2.0, def.sizeZ() + 0.06);
                out.add(new Spot(p[0], m.origin.getY() + (m.level >= 2 ? 10.0 : 9.0), p[1], (m.rot & 3) * 90f, 2f));
            }
        }
        // over the Keep's front door
        Clan.PlacedModule keep = clan.firstOf("keep");
        ModuleDefinition def = keep == null ? null : Definitions.modules().get("keep");
        if (def != null && keep.blueprint != 0) {
            int[] door = def.level(keep.level).marks().get("door");
            if (door != null) {
                double[] p = toWorld(def, keep, door[0] + 0.5, door[2] + 1.06);
                out.add(new Spot(p[0], keep.origin.getY() + 4.5, p[1], (keep.rot & 3) * 90f, 1.5f));
            }
        }
        return out;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 60 != 23) return;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (clan.heart == null || !clan.heartDim.equals(Level.OVERWORLD.location().toString())) continue;
            refresh(level, clan);
        }
    }

    /** Takes down crests that no longer belong (old crest, old ring, turned Keep) and puts up the missing ones. Returns how many hang. */
    public static int refresh(ServerLevel level, Clan clan) {
        Area land = clan.walledLand();
        if (land == null) return 0;
        List<Spot> spots = spots(clan);
        String look = LOOK + clan.crest;
        boolean[] have = new boolean[spots.size()];
        AABB box = new AABB(land.minX() - 4, level.getMinBuildHeight(), land.minZ() - 4, land.maxX() + 5, level.getMaxBuildHeight(), land.maxZ() + 5);
        for (Display.ItemDisplay d : level.getEntitiesOfClass(Display.ItemDisplay.class, box, e -> e.getTags().contains(TAG))) {
            int match = -1;
            for (int i = 0; i < spots.size(); i++) if (!have[i] && spots.get(i).at(d) && d.getTags().contains(look)) match = i;
            if (match >= 0) have[match] = true;
            else d.discard();
        }
        int hanging = 0;
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            if (have[i]) {
                hanging++;
                continue;
            }
            BlockPos at = BlockPos.containing(s.x(), s.y(), s.z());
            if (!level.isLoaded(at) || !level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(at))) continue;
            if (hang(level, clan, s, look)) hanging++;
        }
        return hanging;
    }

    private static boolean hang(ServerLevel level, Clan clan, Spot s, String look) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:item_display");
        ItemStack stack = new ItemStack(KingdomItems.CREST.get());
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(Kingdoms.CRESTS.indexOf(clan.crest) + 1));
        tag.put("item", stack.save(level.registryAccess()));
        tag.putString("billboard", "fixed");
        CompoundTag transform = new CompoundTag();
        transform.put("translation", floats(0f, 0f, 0f));
        transform.put("left_rotation", floats(0f, 0f, 0f, 1f));
        transform.put("right_rotation", floats(0f, 0f, 0f, 1f));
        transform.put("scale", floats(s.scale(), s.scale(), s.scale()));
        tag.put("transformation", transform);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(TAG));
        tags.add(StringTag.valueOf(look));
        tag.put("Tags", tags);
        Entity e = EntityType.loadEntityRecursive(tag, level, made -> {
            made.moveTo(s.x(), s.y(), s.z(), s.yaw(), 0f);
            return made;
        });
        if (e == null) return false;
        level.addFreshEntity(e);
        return level.getEntity(e.getUUID()) != null;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) list.add(FloatTag.valueOf(v));
        return list;
    }

    /** A crest whose kingdom is gone (disbanded, or the Heart picked up, while its chunk was away) is dropped as it loads. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.getEntity().getTags().contains(TAG)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity e = event.getEntity();
        for (Clan clan : KingdomData.get(level.getServer()).clans().values()) {
            Area land = clan.walledLand();
            if (land != null && level.dimension().location().toString().equals(clan.heartDim)
                    && land.grow(4).contains(clan.heartDim, e.getBlockX(), e.getBlockZ())) return;
        }
        event.setCanceled(true);
    }
}
