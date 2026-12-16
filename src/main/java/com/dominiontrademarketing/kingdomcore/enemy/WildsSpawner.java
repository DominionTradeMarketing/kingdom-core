package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.land.Land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Makes sure the world's own enemies actually turn up. Vanilla's spawner shares the monster cap with zombies,
 * skeletons and the rest, and our enemies are a small slice of its pick, so in play they were almost never seen.
 * Every 10 seconds, for each player out in the wilds (tier 1 ring or further, overworld, survival), this may spawn
 * one group of Kingdom Core enemies 20 to 40 blocks away. It picks from the same biome spawn lists (the biome
 * modifier files) and checks the same placement rules (light, caves, distance ring), so the rules stay in one place.
 * Draft numbers, tuned in play testing.
 */
public final class WildsSpawner {
    public static final int PERIOD_TICKS = 200;
    /** Chance per player per check. */
    public static final double CHANCE = 0.4;
    /** No new group while this many of our enemies are already near the player. */
    public static final int LOCAL_CAP = 5;
    private static final int CAP_RADIUS = 48;
    private static final int MIN_DIST = 20, MAX_DIST = 40;
    private static final int TRIES = 16;

    private WildsSpawner() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % PERIOD_TICKS != 0) return;
        ServerLevel level = server.overworld();
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;
            if (level.getRandom().nextDouble() >= CHANCE) continue;
            trySpawn(level, player.blockPosition(), level.getRandom());
        }
    }

    /** Our enemies near a spot (any tier). */
    public static int nearby(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(at).inflate(CAP_RADIUS),
                m -> m instanceof Enemy && ours(m.getType())).size();
    }

    static boolean ours(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace().equals(KingdomCore.MODID);
    }

    /** The Kingdom Core monsters on this biome's spawn list (from the biome modifier files). */
    public static List<MobSpawnSettings.SpawnerData> candidates(ServerLevel level, BlockPos at) {
        List<MobSpawnSettings.SpawnerData> out = new ArrayList<>();
        for (MobSpawnSettings.SpawnerData d : level.getBiome(at).value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap()) {
            if (ours(d.type)) out.add(d);
        }
        return out;
    }

    /**
     * Tries to spawn one group of our enemies around {@code center}. Returns how many spawned (0 if none fit:
     * wrong ring, too bright, no room, already crowded, or inside town or another protected place).
     */
    public static int trySpawn(ServerLevel level, BlockPos center, RandomSource random) {
        if (level.dimension() != Level.OVERWORLD) return 0;
        if (EnemySpawns.tierAt(level.getServer(), center) < 1) return 0;
        if (nearby(level, center) >= LOCAL_CAP) return 0;
        boolean underground = !level.canSeeSky(center.above()) && center.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ()) - 8;
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            int dist = MIN_DIST + random.nextInt(MAX_DIST - MIN_DIST + 1);
            int x = center.getX() + (int) Math.round(Math.cos(a) * dist);
            int z = center.getZ() + (int) Math.round(Math.sin(a) * dist);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos spot = underground ? caveSpot(level, x, center.getY(), z) : surfaceSpot(level, x, z);
            if (spot == null) continue;
            if (Land.ownerAt(level.getServer(), level.dimension(), spot) != null) continue;
            if (level.getNearestPlayer(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 16, false) != null) continue;
            List<MobSpawnSettings.SpawnerData> list = candidates(level, spot);
            if (list.isEmpty()) continue;
            MobSpawnSettings.SpawnerData pick = pick(list, random);
            if (pick == null) continue;
            int n = spawnGroup(level, pick, spot, random);
            if (n > 0) return n;
        }
        return 0;
    }

    private static MobSpawnSettings.SpawnerData pick(List<MobSpawnSettings.SpawnerData> list, RandomSource random) {
        int total = 0;
        for (var d : list) total += d.getWeight().asInt();
        if (total <= 0) return null;
        int r = random.nextInt(total);
        for (var d : list) {
            r -= d.getWeight().asInt();
            if (r < 0) return d;
        }
        return list.get(list.size() - 1);
    }

    @SuppressWarnings("unchecked")
    private static int spawnGroup(ServerLevel level, MobSpawnSettings.SpawnerData data, BlockPos spot, RandomSource random) {
        EntityType<? extends Mob> type = (EntityType<? extends Mob>) data.type;
        int count = data.minCount + random.nextInt(Math.max(1, data.maxCount - data.minCount + 1));
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            BlockPos p = i == 0 ? spot : spot.offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            if (!SpawnPlacements.isSpawnPositionOk(type, level, p)) continue;
            if (!SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, p, random)) continue;
            if (!level.noCollision(type.getSpawnAABB(p.getX() + 0.5, p.getY(), p.getZ() + 0.5))) continue;
            Mob mob = type.create(level);
            if (mob == null) continue;
            mob.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, random.nextFloat() * 360, 0);
            if (!mob.checkSpawnObstruction(level)) {
                mob.discard();
                continue;
            }
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(p), MobSpawnType.NATURAL, null);
            level.addFreshEntityWithPassengers(mob);
            spawned++;
        }
        return spawned;
    }

    private static BlockPos surfaceSpot(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos p = new BlockPos(x, y, z);
        if (!level.getBlockState(p.below()).isSolid() || !level.getFluidState(p).isEmpty()) return null;
        return p;
    }

    /** An open floor within 10 blocks up or down of the player's height. */
    private static BlockPos caveSpot(ServerLevel level, int x, int y0, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = 0; dy <= 10; dy++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                int y = y0 + dy * sign;
                m.set(x, y, z);
                if (level.getBlockState(m).isAir() && level.getBlockState(m.above()).isAir()
                        && level.getBlockState(m.below()).isSolid() && level.getFluidState(m).isEmpty()) {
                    return m.immutable();
                }
                if (dy == 0) break;
            }
        }
        return null;
    }
}
