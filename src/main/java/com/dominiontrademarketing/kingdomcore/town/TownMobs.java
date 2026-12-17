package com.dominiontrademarketing.kingdomcore.town;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.Area;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * The town's own villagers, guards and animals (town.json "mobs"). Play test 2026-12-16 found the map full of
 * dots, villagers on roofs and empty pens: every re-placement of the town spawned a new set while the old set
 * still sat in chunks that weren't loaded (entities load a moment after their chunk's blocks), so old copies came
 * back. Now each set carries a generation tag, older or untagged copies inside the town are removed as they
 * load, each spot remembers the mob standing on it, and spots whose mob died are filled again.
 * Monsters don't spawn naturally inside the town.
 */
public final class TownMobs {
    public static final String TAG = "kingdom_core_town_mob";
    private static final String SPOT = TAG + "_spot_";
    /** Spots whose mob died are refilled this often (ticks) when their chunk is loaded. */
    private static final int REFILL_EVERY = 20 * 120;
    /** Extra blocks around the town zone where monsters don't spawn either. */
    private static final int MONSTER_MARGIN = 16;

    private TownMobs() {}

    public static int newGeneration(ServerLevel level) {
        return KingdomData.get(level.getServer()).nextTownMobGen();
    }

    /** Spawns the mob for spot {@code index}. Returns false if the type is unknown or there's no room. */
    public static boolean spawn(ServerLevel level, BlockPos origin, TownBuilder.MobSpot m, int index, int gen) {
        Optional<EntityType<?>> type = EntityType.byString(m.type());
        if (type.isEmpty()) return false;
        Entity e = type.get().create(level);
        if (e == null) return false;
        BlockPos p = origin.offset(m.pos());
        e.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
        if (!level.noCollision(e)) {
            KingdomCore.LOGGER.warn("Town mob {} skipped: no room at {}", m.type(), p.toShortString());
            return false;
        }
        if (e instanceof Mob mob) {
            mob.setPersistenceRequired();
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(p), MobSpawnType.STRUCTURE, null);
        }
        if (m.name() != null) e.setCustomName(Component.literal(m.name()));
        e.addTag(TAG);
        e.addTag(TAG + "_" + gen);
        e.addTag(SPOT + index);
        level.addFreshEntity(e);
        KingdomData data = KingdomData.get(level.getServer());
        data.townMobIds().put(index, e.getUUID());
        data.setDirty();
        return true;
    }

    /** Spawns the mobs of spots that have none (it died). Returns how many were brought back. */
    public static int refill(ServerLevel level, TownBuilder.Meta meta, BlockPos origin) {
        return refill(level, meta, origin, false);
    }

    private static int refill(ServerLevel level, TownBuilder.Meta meta, BlockPos origin, boolean loadedOnly) {
        KingdomData data = KingdomData.get(level.getServer());
        int gen = data.townMobGen();
        if (gen == 0) gen = data.nextTownMobGen();
        int n = 0;
        for (int i = 0; i < meta.mobs().size(); i++) {
            UUID id = data.townMobIds().get(i);
            if (id != null) {
                Entity e = level.getEntity(id);
                if (e == null || e.isAlive()) continue; // alive, or in a chunk that isn't loaded right now
                data.townMobIds().remove(i);
            }
            BlockPos p = origin.offset(meta.mobs().get(i).pos());
            if (loadedOnly && !level.isPositionEntityTicking(p)) continue;
            level.getChunk(p); // load it so the mob can be added
            if (spawn(level, origin, meta.mobs().get(i), i, gen)) n++;
        }
        if (n > 0) KingdomCore.LOGGER.info("Town mobs: brought back {}", n);
        return n;
    }

    /** Every couple of minutes, refill spots in loaded chunks (pens stay full, the market stays busy). */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % REFILL_EVERY != 0) return;
        KingdomData data = KingdomData.get(server);
        BlockPos origin = data.townOrigin();
        if (origin == null || data.townMobGen() == 0) return;
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (meta == null) return;
        refill(server.overworld(), meta, origin, true);
    }

    /** Whether an entity is one of the kinds the town spawns for itself. */
    static boolean townKind(Entity e) {
        return e instanceof AbstractVillager || e instanceof IronGolem || e instanceof Animal;
    }

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level) || e instanceof Player) return;
        if (!level.dimension().equals(Level.OVERWORLD) || NpcManager.isNpc(e)) return;
        KingdomData data = KingdomData.get(level.getServer());
        if (e.getTags().contains(TAG)) {
            if (!isCurrent(e.getTags(), data.townMobGen())) event.setCanceled(true);
            return;
        }
        // untagged villagers and animals inside the town, loaded from disk: copies from a placement before the
        // tags existed. Each chunk is cleared once, on the tick its entities first load after the town is placed.
        if (!event.loadedFromDisk() || !townKind(e) || e.hasCustomName() && !(e instanceof AbstractVillager)) return;
        Area town = data.zones().get("town");
        BlockPos p = e.blockPosition();
        if (town == null || data.townMobGen() == 0 || !town.contains(Area.OVERWORLD, p.getX(), p.getZ())) return;
        long chunk = ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4);
        long now = level.getGameTime();
        Long cleared = data.townMobPurged().get(chunk);
        if (cleared == null) {
            data.townMobPurged().put(chunk, now);
            data.setDirty();
            cleared = now;
        }
        if (cleared == now) event.setCanceled(true);
    }

    /** True if a town mob's tags mark it as from the latest placement. */
    public static boolean isCurrent(java.util.Set<String> tags, int gen) {
        return gen > 0 && tags.contains(TAG + "_" + gen);
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        Entity e = event.getEntity();
        if (e.level().isClientSide() || !e.getTags().contains(TAG) || !(e.level() instanceof ServerLevel level)) return;
        KingdomData data = KingdomData.get(level.getServer());
        for (Map.Entry<Integer, UUID> en : data.townMobIds().entrySet()) {
            if (en.getValue().equals(e.getUUID())) {
                data.townMobIds().remove(en.getKey());
                data.setDirty();
                return;
            }
        }
    }

    /** No natural monster spawns inside the town or just outside its walls. */
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getEntity() instanceof Enemy)) return;
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION && type != MobSpawnType.PATROL
                && type != MobSpawnType.EVENT) return;
        if (!(event.getLevel().getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        Area town = KingdomData.get(level.getServer()).zones().get("town");
        if (town != null && town.grow(MONSTER_MARGIN).contains(Area.OVERWORLD, (int) Math.floor(event.getX()), (int) Math.floor(event.getZ()))) {
            event.setSpawnCancelled(true);
        }
    }

    /** Town mobs of the latest placement standing in the given box (boot check). */
    public static int countCurrent(ServerLevel level, net.minecraft.world.phys.AABB box) {
        int gen = KingdomData.get(level.getServer()).townMobGen();
        return level.getEntities((Entity) null, box, e -> e.getTags().contains(TAG) && isCurrent(e.getTags(), gen) && e.isAlive()).size();
    }

    /** Town mobs of an older placement standing in the given box (boot check: must be 0). */
    public static int countStale(ServerLevel level, net.minecraft.world.phys.AABB box) {
        int gen = KingdomData.get(level.getServer()).townMobGen();
        return level.getEntities((Entity) null, box, e -> e.getTags().contains(TAG) && !isCurrent(e.getTags(), gen)).size();
    }
}
