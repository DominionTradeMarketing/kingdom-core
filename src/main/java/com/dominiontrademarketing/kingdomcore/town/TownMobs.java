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
import net.minecraft.world.entity.PathfinderMob;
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
    /**
     * Extra blocks around the town zone where monsters don't spawn either: the whole reshaped slope outside the
     * walls and well beyond. Play test 2026-12-17: ~40 enemies crowded outside the north wall with the old 16,
     * and the person got blown up every time they left spawn. Draft: 150 blocks beyond the walls is safe.
     */
    public static final int MONSTER_MARGIN = 150;
    /** Wild monsters that still walk in close (chasing a player) are sent off this near the walls. */
    private static final int WALL_CLEAR_MARGIN = 32;
    /** How often (ticks) farm animals outside their pens are put back. */
    private static final int PEN_CHECK_EVERY = 20 * 5;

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
            restrictToPen(mob, origin, m);
            if (m.merchant() != null) makeMerchant(mob, m);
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

    /**
     * Every couple of minutes, refill spots in loaded chunks (pens stay full, the market stays busy). Every few
     * seconds, farm animals are kept in their pens.
     */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % INSIDE_CHECK_EVERY == 0) clearInside(server.overworld());
        boolean refill = server.getTickCount() % REFILL_EVERY == 0;
        if (!refill && server.getTickCount() % PEN_CHECK_EVERY != 0) return;
        KingdomData data = KingdomData.get(server);
        BlockPos origin = data.townOrigin();
        if (origin == null || data.townMobGen() == 0) return;
        TownBuilder.Meta meta = meta(server);
        if (meta == null) return;
        if (refill) {
            refill(server.overworld(), meta, origin, true);
            restockMerchants(server.overworld(), meta);
        }
        keepInPens(server.overworld(), meta, origin);
        keepDry(server.overworld(), meta);
        clearWalls(server.overworld());
    }

    /**
     * The town is a safe place: wild monsters at its walls (or that got inside) are removed, so players never
     * look out over a crowd of enemies pressed against the wall. Named, persistent (bosses, quest mobs) and
     * tagged mobs stay. Returns how many were removed.
     */
    public static int clearWalls(ServerLevel level) {
        Area town = KingdomData.get(level.getServer()).zones().get("town");
        if (town == null) return 0;
        Area near = town.grow(WALL_CLEAR_MARGIN);
        var box = new net.minecraft.world.phys.AABB(near.minX(), level.getMinBuildHeight(), near.minZ(),
                near.maxX() + 1, level.getMaxBuildHeight(), near.maxZ() + 1);
        int removed = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, box, TownMobs::wildMonster)) {
            m.discard();
            removed++;
        }
        return removed;
    }

    /** How often (ticks) hostiles inside the walls are looked for. */
    private static final int INSIDE_CHECK_EVERY = 20;
    /** A hostile with at least this much max health is a boss: walked back out instead of removed. */
    private static final double BOSS_HEALTH = 150;
    /** Admins can tag a hostile with this to keep it in town (a show fight, a test). */
    public static final String ALLOWED_TAG = "kingdom_core_town_ok";

    /**
     * Play test 2026-12-18: "They spawned in town" (three hostile enemies under the Training Yard roof).
     * {@link #clearWalls} skips named and persistent monsters, so anything that wasn't a plain wild spawn (world
     * event waves, raiders, quest mobs, anything that followed a player through the gate) could stand in town for
     * good. Inside the town itself nothing hostile stays, whatever spawned it: it is removed within a second, and
     * a boss is put back outside with its target dropped. Left alone: the town's own mobs, NPCs, frozen (NoAI)
     * mobs and ones an admin tagged {@link #ALLOWED_TAG}. Returns how many were removed or moved.
     */
    public static int clearInside(ServerLevel level) {
        Area town = KingdomData.get(level.getServer()).zones().get("town");
        if (town == null) return 0;
        var box = new net.minecraft.world.phys.AABB(town.minX(), level.getMinBuildHeight(), town.minZ(),
                town.maxX() + 1, level.getMaxBuildHeight(), town.maxZ() + 1);
        int n = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, box, TownMobs::hostileInTown)) {
            if (m.getMaxHealth() >= BOSS_HEALTH && sendOutside(level, m, town)) {
                KingdomCore.LOGGER.info("Town: {} walked back outside the walls", m.getType().getDescriptionId());
            } else {
                KingdomCore.LOGGER.info("Town: removed hostile {} at {} (tags {})", m.getType().getDescriptionId(),
                        m.blockPosition().toShortString(), m.getTags());
                m.discard();
            }
            n++;
        }
        return n;
    }

    /** Anything hostile that isn't part of the town. */
    public static boolean hostileInTown(Mob m) {
        return m.isAlive() && m instanceof Enemy && !m.isNoAi() && !m.getTags().contains(TAG)
                && !m.getTags().contains(ALLOWED_TAG) && !NpcManager.isNpc(m);
    }

    /** Puts a boss on the ground 48 blocks outside the nearest town edge and makes it forget its target. */
    private static boolean sendOutside(ServerLevel level, Mob m, Area town) {
        int x = m.getBlockX(), z = m.getBlockZ();
        int west = x - town.minX(), east = town.maxX() - x, north = z - town.minZ(), south = town.maxZ() - z;
        int least = Math.min(Math.min(west, east), Math.min(north, south));
        int out = WALL_CLEAR_MARGIN + 16;
        if (least == west) x = town.minX() - out;
        else if (least == east) x = town.maxX() + out;
        else if (least == north) z = town.minZ() - out;
        else z = town.maxZ() + out;
        if (!level.hasChunk(x >> 4, z >> 4)) return false;
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        m.setTarget(null);
        m.getNavigation().stop();
        m.teleportTo(x + 0.5, y, z + 0.5);
        return true;
    }

    public static boolean wildMonster(Mob m) {
        return m.isAlive() && m instanceof Enemy && !m.isPersistenceRequired() && !m.hasCustomName()
                && !m.getTags().contains(TAG) && !NpcManager.isNpc(m)
                && m.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
    }

    private static TownBuilder.Meta cachedMeta;
    private static MinecraftServer cachedFor;

    private static TownBuilder.Meta meta(MinecraftServer server) {
        if (cachedFor != server || cachedMeta == null) {
            cachedMeta = TownBuilder.loadMeta(server);
            cachedFor = server;
        }
        return cachedMeta;
    }

    /**
     * Play test 2026-12-17: farm animals stood outside their pens. Each pen animal wanders only near the middle of
     * its pen (a home the game doesn't save, so it is set again after a restart), and one that still got out (a
     * gate left open, a fence broken) is walked back to its spot. Returns how many were brought back.
     */
    public static int keepInPens(ServerLevel level, TownBuilder.Meta meta, BlockPos origin) {
        KingdomData data = KingdomData.get(level.getServer());
        int back = 0;
        for (Map.Entry<Integer, UUID> en : data.townMobIds().entrySet()) {
            int i = en.getKey();
            if (i < 0 || i >= meta.mobs().size()) continue;
            TownBuilder.MobSpot m = meta.mobs().get(i);
            if (m.pen() == null) continue;
            Entity e = level.getEntity(en.getValue());
            if (!(e instanceof Mob mob) || !e.isAlive()) continue;
            restrictToPen(mob, origin, m);
            if (m.inPen(origin, e.getX(), e.getZ()) || e.isPassenger() || e.isVehicle() || mob.isLeashed()) continue;
            BlockPos p = origin.offset(m.pos());
            mob.getNavigation().stop();
            e.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            if (m.merchant() != null) makeMerchant(mob, m);
            back++;
        }
        if (back > 0) KingdomCore.LOGGER.info("Town mobs: {} put back in their pens, stalls or inside the walls", back);
        return back;
    }

    /**
     * Play test 2026-12-17: villagers and cats kept ending up in the market fountain. The fountain now has a
     * parapet nothing can walk over, and as a backstop any townsperson, cat or guard found in water (fountain,
     * river, well) is put on the nearest dry ground. Farm animals in pens are left alone (their pens have a
     * water hole to drink from). Returns how many were moved.
     */
    public static int keepDry(ServerLevel level, TownBuilder.Meta meta) {
        KingdomData data = KingdomData.get(level.getServer());
        int moved = 0;
        for (Map.Entry<Integer, UUID> en : data.townMobIds().entrySet()) {
            int i = en.getKey();
            if (i < 0 || i >= meta.mobs().size()) continue;
            Entity e = level.getEntity(en.getValue());
            if (!(e instanceof Mob mob) || !e.isAlive() || !e.isInWater() || e.isPassenger() || mob.isLeashed()) continue;
            if (meta.mobs().get(i).pen() != null && !(e instanceof AbstractVillager)) continue;
            BlockPos to = dryLand(level, e.blockPosition(), Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
            if (to == null) continue;
            mob.getNavigation().stop();
            e.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
            moved++;
        }
        if (moved > 0) KingdomCore.LOGGER.info("Town mobs: {} taken out of the water", moved);
        return moved;
    }

    /**
     * The nearest spot within 10 blocks of {@code near} (and inside x0..x1, z0..z1) where a mob can stand on dry
     * ground: a sturdy block below, two blocks of open air with no water. Null if there's none.
     */
    public static BlockPos dryLand(ServerLevel level, BlockPos near, int x0, int z0, int x1, int z1) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int r = 1; r <= 10; r++) {
            BlockPos best = null;
            double bestD = Double.MAX_VALUE;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = near.getX() + dx, z = near.getZ() + dz;
                    if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                    for (int dy = -3; dy <= 3; dy++) {
                        int y = near.getY() + dy;
                        if (!standable(level, m, x, y, z)) continue;
                        double d = dx * dx + dz * dz + dy * dy * 4;
                        if (d < bestD) {
                            bestD = d;
                            best = new BlockPos(x, y, z);
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean standable(ServerLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        m.set(x, y - 1, z);
        var below = level.getBlockState(m);
        if (!below.isFaceSturdy(level, m, net.minecraft.core.Direction.UP) || !below.getFluidState().isEmpty()) return false;
        for (int k = 0; k < 2; k++) {
            m.set(x, y + k, z);
            var s = level.getBlockState(m);
            if (!s.getCollisionShape(level, m).isEmpty() || !s.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    /**
     * Market stall trader (play test 2026-12-17: stall villagers wandered off and left town): a villager of the
     * stall's profession that stands still behind the counter facing the customers. It can't lose its job (it
     * has trade experience) and its stock is topped up by {@link #restockMerchants}.
     */
    static void makeMerchant(Mob mob, TownBuilder.MobSpot m) {
        if (!(mob instanceof net.minecraft.world.entity.npc.Villager v)) return;
        var prof = net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION
                .getOptional(net.minecraft.resources.ResourceLocation.parse(m.merchant().contains(":") ? m.merchant() : "minecraft:" + m.merchant()));
        if (prof.isPresent()) {
            v.setVillagerData(v.getVillagerData().setProfession(prof.get()).setLevel(2));
            v.setVillagerXp(10);
        }
        v.setNoAi(true);
        v.setYRot(m.yaw());
        v.setYHeadRot(m.yaw());
        v.setYBodyRot(m.yaw());
        v.getOffers(); // trades now, so they're there on the first click
    }

    /** Puts every stall trader's stock back (a standing trader never walks to a job site to restock). */
    static int restockMerchants(ServerLevel level, TownBuilder.Meta meta) {
        KingdomData data = KingdomData.get(level.getServer());
        int n = 0;
        for (Map.Entry<Integer, UUID> en : data.townMobIds().entrySet()) {
            int i = en.getKey();
            if (i < 0 || i >= meta.mobs().size() || meta.mobs().get(i).merchant() == null) continue;
            if (level.getEntity(en.getValue()) instanceof net.minecraft.world.entity.npc.Villager v && v.isAlive()) {
                if (!v.isNoAi()) makeMerchant(v, meta.mobs().get(i));
                v.restock();
                n++;
            }
        }
        return n;
    }

    private static void restrictToPen(Mob mob, BlockPos origin, TownBuilder.MobSpot m) {
        if (m.pen() == null || !(mob instanceof PathfinderMob pm)) return;
        int[] b = m.pen();
        BlockPos center = origin.offset((b[0] + b[2]) / 2, m.pos().getY(), (b[1] + b[3]) / 2);
        int radius = Math.max(1, Math.min(b[2] - b[0], b[3] - b[1]) / 2 - 1);
        if (pm.hasRestriction() && pm.getRestrictCenter().equals(center)) return;
        pm.restrictTo(center, radius);
    }

    /** Whether an entity is one of the kinds the town spawns for itself. */
    static boolean townKind(Entity e) {
        return e instanceof AbstractVillager || e instanceof IronGolem || e instanceof Animal;
    }

    /**
     * Whether an untagged entity found in the town when its chunk first loads is taken for a leftover townsperson or
     * stray animal and dropped. Never a player's pet (play test 2026-12-18: a friend's dogs in town), never a named
     * animal.
     */
    public static boolean purgeable(Entity e) {
        if (!townKind(e) || com.dominiontrademarketing.kingdomcore.qol.Pets.isPet(e)) return false;
        return !e.hasCustomName() || e instanceof AbstractVillager;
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
        if (!event.loadedFromDisk() || !purgeable(e)) return;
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

    /**
     * No natural monster spawns inside the town or just outside its walls, and no wild farm animals or villagers
     * inside it (the town's lit grass drew wild cows and sheep that stood around outside the pens).
     */
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getLevel().getLevel() instanceof ServerLevel level)) return;
        if (blocksSpawn(level, event.getEntity(), event.getSpawnType(), event.getX(), event.getZ())) event.setSpawnCancelled(true);
    }

    /** Whether the town keeps this spawn out (also used by the boot check). */
    public static boolean blocksSpawn(ServerLevel level, Entity e, MobSpawnType type, double x, double z) {
        if (!level.dimension().equals(Level.OVERWORLD) || e.getTags().contains(TAG) || NpcManager.isNpc(e)) return false;
        boolean wild = type == MobSpawnType.NATURAL || type == MobSpawnType.CHUNK_GENERATION;
        boolean monster = e instanceof Enemy && (wild || type == MobSpawnType.PATROL || type == MobSpawnType.EVENT);
        boolean animal = townKind(e) && wild;
        if (!monster && !animal) return false;
        Area town = KingdomData.get(level.getServer()).zones().get("town");
        if (town == null) return false;
        if (monster) town = town.grow(MONSTER_MARGIN);
        return town.contains(Area.OVERWORLD, (int) Math.floor(x), (int) Math.floor(z));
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
