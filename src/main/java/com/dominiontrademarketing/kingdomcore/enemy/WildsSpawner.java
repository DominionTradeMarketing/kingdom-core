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
 * <p>Two extras (play test 2026-12-17: "only bandits right outside town", spiders needed for the first quests):
 * <ul>
 * <li>Vanilla spiders join the pick wherever the biome lists them, day and night. Vanilla only spawns them in the
 * dark; by day a spider is neutral (it fights back only when hit), so daytime ones are easy prey for new players.</li>
 * <li>The pick only counts enemies that can actually spawn at the chosen spot (ring, light, caves), so the first
 * ring by day mixes bandits, thornlings and spiders instead of always rolling a bandit.</li>
 * <li>Wildlife: the biome's own animals (rabbits, sheep, foxes...) are topped up near players out in the wilds,
 * because vanilla only places most animals once, when the land is first made, and hunted land stays empty.</li>
 * </ul>
 * <p>Calmer wilds (play test 2026-12-18: "I have to fight 15 different mobs if I stand still for 10 seconds; half
 * the time I fight 2 other mob types to beat my quest mob"). The cause was vanilla's own spawner: it fills a monster
 * cap of 70 per player with whatever the biome lists, and our enemies may spawn in daylight. Now this spawner is the
 * only source of wild overworld monsters (see {@link #onFinalizeSpawn}), with small local caps, like the fixed
 * camps with a max-mobs cap that RPG servers use (MythicMobs spawners) instead of vanilla's per-player cap.
 * While a player hunts for a quest, the pick near them favours their prey and other enemies come alone.
 * Draft numbers, tuned in play testing.
 */
public final class WildsSpawner {
    public static final int PERIOD_TICKS = 200;
    /** Chance per player per check. */
    public static final double CHANCE = 0.3;
    /** No new group while this many of our enemies are already near the player (first ring: {@link #LOCAL_CAP_RING1}). */
    public static final int LOCAL_CAP = 4;
    public static final int LOCAL_CAP_RING1 = 3;
    /** Biggest group in one spawn. */
    public static final int MAX_GROUP = 3;
    /** A quest prey that can spawn at the spot is picked this often for a player hunting it. */
    public static final double PREY_CHANCE = 0.75;
    /** True while this class places a mob, so {@link #onFinalizeSpawn} lets it through. */
    private static boolean placing;
    private static final int CAP_RADIUS = 48;
    private static final int MIN_DIST = 20, MAX_DIST = 40;
    private static final int TRIES = 16;
    /** Spiders: weight in the pick (bandits are 20; spiders are the first quest) and group size. */
    public static final int SPIDER_WEIGHT = 30;
    private static final int SPIDER_MIN = 1, SPIDER_MAX = 2;
    /** Wildlife: chance per player per check, and no top-up while this many animals are near. */
    public static final double ANIMAL_CHANCE = 0.3;
    public static final int ANIMAL_CAP = 8;
    private static final int ANIMAL_RADIUS = 64;
    /** Wildlife starts just past the town walls, closer than the monsters (passive, so it's safe there). */
    public static final int ANIMAL_MIN_FROM_CENTER = 200;

    private WildsSpawner() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % PERIOD_TICKS != 0) return;
        ServerLevel level = server.overworld();
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;
            // caves are where you go to fight: checked twice as often down there
            if (level.getRandom().nextDouble() < (underground(level, player.blockPosition()) ? CAVE_CHANCE : CHANCE)) trySpawn(level, player.blockPosition(), level.getRandom(),
                    com.dominiontrademarketing.kingdomcore.quest.QuestHunt.targets(player));
            if (level.getRandom().nextDouble() < ANIMAL_CHANCE) tryWildlife(level, player.blockPosition(), level.getRandom());
        }
    }

    /**
     * Caves had no enemies in play (2026-12-19: a friend "hasn't found one"). Three causes, all fixed here and in
     * EnemySpawns: cave enemies only spawned under Y 40 (the caves people walk into are in the hills, Y 100+); the
     * enemies on the surface above counted against the cap for the cave below; and a random spot 20 to 40 blocks away
     * at the player's height is rock nearly every time. Underground, the cap counts only what is down there, the
     * spots are nearer and tried more often, and cave enemies no longer need pitch dark (caves have lights now).
     */
    public static final double CAVE_CHANCE = 0.6;
    private static final int CAVE_MIN_DIST = 12, CAVE_MAX_DIST = 30, CAVE_TRIES = 64;

    /** Whether a spot is down in a cave: no sky, well under the ground top. */
    public static boolean underground(ServerLevel level, BlockPos p) {
        return !level.canSeeSky(p.above()) && p.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) - 8;
    }

    /** Our enemies near a spot that are underground too and within 20 blocks of its height (the cap for a cave). */
    public static int nearbyUnderground(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(at).inflate(CAP_RADIUS, 20, CAP_RADIUS),
                m -> m instanceof Enemy && (ours(m.getType()) || m.getType() == EntityType.SPIDER || m.getType() == EntityType.CAVE_SPIDER)
                        && !level.canSeeSky(m.blockPosition().above())).size();
    }

    /** Our enemies near a spot (any tier). */
    public static int nearby(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(at).inflate(CAP_RADIUS),
                m -> m instanceof Enemy && (ours(m.getType()) || m.getType() == EntityType.SPIDER)).size();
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
     * Everything that may spawn at this exact spot right now, with its weight: our enemies whose spawn rules pass
     * (ring, light, caves) plus spiders in any light where the biome has them.
     */
    public static List<MobSpawnSettings.SpawnerData> eligible(ServerLevel level, BlockPos spot, RandomSource random) {
        List<MobSpawnSettings.SpawnerData> out = new ArrayList<>();
        for (MobSpawnSettings.SpawnerData d : level.getBiome(spot).value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap()) {
            if (d.type == EntityType.SPIDER) {
                if (spiderCanSpawn(level, spot, random)) out.add(new MobSpawnSettings.SpawnerData(EntityType.SPIDER, SPIDER_WEIGHT, SPIDER_MIN, SPIDER_MAX));
            } else if (d.type == EntityType.SLIME) { // swamp bounties: vanilla's spawner no longer places them
                if (canSpawnAt(EntityType.SLIME, level, spot, random)) out.add(d);
            } else if (ours(d.type) && fits(d.type, level, spot, random)) {
                out.add(d);
            }
        }
        return out;
    }

    public static boolean fits(EntityType<?> type, ServerLevel level, BlockPos p, RandomSource random) {
        return SpawnPlacements.isSpawnPositionOk(type, level, p)
                && SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, p, random);
    }

    /**
     * Whether {@code type} may be placed at this spot by our wild rules: our enemies by their own spawn rules (ring,
     * light, caves, but not the biome), vanilla spiders, cave spiders and slimes like {@link #spiderCanSpawn}.
     */
    public static boolean canSpawnAt(EntityType<?> type, ServerLevel level, BlockPos p, RandomSource random) {
        if (type == EntityType.SPIDER || type == EntityType.CAVE_SPIDER || type == EntityType.SLIME) {
            return level.getDifficulty() != Difficulty.PEACEFUL
                    && SpawnPlacements.isSpawnPositionOk(type, level, p)
                    && Mob.checkMobSpawnRules(cast(type), level, MobSpawnType.NATURAL, p, random)
                    && EnemySpawns.ringAllows(level, MobSpawnType.NATURAL, p, 1);
        }
        // Plain animals for quests (cows for leather): the biome-free animal rules (grass, light) outside protected land.
        if (type.getCategory() == MobCategory.CREATURE) return fits(type, level, p, random);
        return ours(type) && fits(type, level, p, random);
    }

    @SuppressWarnings("unchecked")
    private static EntityType<? extends Mob> cast(EntityType<?> type) {
        return (EntityType<? extends Mob>) type;
    }

    /**
     * Quest hunt helper: places up to {@code count} of {@code type} around {@code spot} (spot first, then nearby),
     * each checked with {@link #canSpawnAt}. Returns the mobs placed.
     */
    public static List<Mob> spawnFor(ServerLevel level, EntityType<?> type, BlockPos spot, int count, RandomSource random) {
        List<Mob> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BlockPos p = i == 0 ? spot : spot.offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            if (!canSpawnAt(type, level, p, random)) continue;
            if (!level.noCollision(type.getSpawnAABB(p.getX() + 0.5, p.getY(), p.getZ() + 0.5))) continue;
            if (!(type.create(level) instanceof Mob mob)) continue;
            mob.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, random.nextFloat() * 360, 0);
            if (!mob.checkSpawnObstruction(level)) {
                mob.discard();
                continue;
            }
            if (!place(level, mob, p)) continue;
            out.add(mob);
        }
        return out;
    }

    /** Finalizes and adds a mob as a natural spawn (town and land rules still apply). False if it was cancelled. */
    private static boolean place(ServerLevel level, Mob mob, BlockPos p) {
        placing = true;
        try {
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(p), MobSpawnType.NATURAL, null);
        } finally {
            placing = false;
        }
        if (mob.isSpawnCancelled()) {
            mob.discard();
            return false;
        }
        level.addFreshEntityWithPassengers(mob);
        return true;
    }

    /**
     * Vanilla's natural spawner no longer places wild monsters in the overworld; this class does, with its caps.
     * Spawners, structures, commands, eggs, events and boss summons are untouched.
     */
    public static void onFinalizeSpawn(net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent event) {
        if (!(event.getLevel().getLevel() instanceof ServerLevel level)) return;
        if (blocksNatural(level, event.getEntity(), event.getSpawnType())) event.setSpawnCancelled(true);
    }

    /** Whether this is a vanilla-spawner wild monster in the overworld (also used by the boot check). */
    public static boolean blocksNatural(Level level, net.minecraft.world.entity.Entity e, MobSpawnType type) {
        if (placing || !level.dimension().equals(Level.OVERWORLD) || !(e instanceof Enemy)) return false;
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return false;
        return ours(e.getType()) || VanillaSpawns.ALLOWED.contains(e.getType());
    }

    /** Spiders: vanilla's rules minus the darkness, plus our first ring (never in or next to town). */
    static boolean spiderCanSpawn(ServerLevel level, BlockPos p, RandomSource random) {
        return level.getDifficulty() != Difficulty.PEACEFUL
                && SpawnPlacements.isSpawnPositionOk(EntityType.SPIDER, level, p)
                && Mob.checkMobSpawnRules(EntityType.SPIDER, level, MobSpawnType.NATURAL, p, random)
                && EnemySpawns.ringAllows(level, MobSpawnType.NATURAL, p, 1);
    }

    /**
     * Tries to spawn one group of our enemies around {@code center}. Returns how many spawned (0 if none fit:
     * wrong ring, too bright, no room, already crowded, or inside town or another protected place).
     */
    public static int trySpawn(ServerLevel level, BlockPos center, RandomSource random) {
        return trySpawn(level, center, random, java.util.Set.of());
    }

    /**
     * As {@link #trySpawn(ServerLevel, BlockPos, RandomSource)} for a player hunting {@code prey}: a prey creature
     * that fits the spot is picked {@link #PREY_CHANCE} of the time, and anything else comes alone.
     */
    public static int trySpawn(ServerLevel level, BlockPos center, RandomSource random, java.util.Set<EntityType<?>> prey) {
        if (level.dimension() != Level.OVERWORLD) return 0;
        int tier = EnemySpawns.tierAt(level.getServer(), center);
        if (tier < 1) return 0;
        boolean underground = underground(level, center);
        int room = capAt(tier) - (underground ? nearbyUnderground(level, center) : nearby(level, center));
        if (room <= 0) return 0;
        int tries = underground ? CAVE_TRIES : TRIES, minDist = underground ? CAVE_MIN_DIST : MIN_DIST, maxDist = underground ? CAVE_MAX_DIST : MAX_DIST;
        for (int i = 0; i < tries; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            int dist = minDist + random.nextInt(maxDist - minDist + 1);
            int x = center.getX() + (int) Math.round(Math.cos(a) * dist);
            int z = center.getZ() + (int) Math.round(Math.sin(a) * dist);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos spot = underground ? caveSpot(level, x, center.getY(), z) : surfaceSpot(level, x, z);
            if (spot == null) continue;
            if (Land.ownerAt(level.getServer(), level.dimension(), spot) != null) continue;
            if (level.getNearestPlayer(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, underground ? 10 : 16, false) != null) continue;
            if (underground && level.canSeeSky(spot)) continue;
            List<MobSpawnSettings.SpawnerData> list = eligible(level, spot, random);
            if (list.isEmpty()) continue;
            MobSpawnSettings.SpawnerData pick = null;
            List<MobSpawnSettings.SpawnerData> wanted = new ArrayList<>();
            for (var d : list) if (prey.contains(d.type)) wanted.add(d);
            if (!wanted.isEmpty() && random.nextDouble() < PREY_CHANCE) pick = pick(wanted, random);
            if (pick == null) pick = pick(list, random);
            if (pick == null) continue;
            int max = Math.min(room, MAX_GROUP);
            if (!prey.isEmpty() && !prey.contains(pick.type)) max = 1;
            int n = spawnGroup(level, pick, spot, random, max);
            if (n > 0) return n;
        }
        return 0;
    }

    /** How many of our enemies may be near a player before no more spawn, by ring. */
    public static int capAt(int tier) {
        return tier <= 1 ? LOCAL_CAP_RING1 : LOCAL_CAP;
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
    private static int spawnGroup(ServerLevel level, MobSpawnSettings.SpawnerData data, BlockPos spot, RandomSource random, int max) {
        EntityType<? extends Mob> type = (EntityType<? extends Mob>) data.type;
        int count = Math.min(max, data.minCount + random.nextInt(Math.max(1, data.maxCount - data.minCount + 1)));
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            BlockPos p = i == 0 ? spot : spot.offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            boolean pest = type == EntityType.SPIDER || type == EntityType.SLIME || type == EntityType.CAVE_SPIDER;
            if (pest ? !canSpawnAt(type, level, p, random) : !fits(type, level, p, random)) continue;
            if (!level.noCollision(type.getSpawnAABB(p.getX() + 0.5, p.getY(), p.getZ() + 0.5))) continue;
            Mob mob = type.create(level);
            if (mob == null) continue;
            mob.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, random.nextFloat() * 360, 0);
            if (!mob.checkSpawnObstruction(level)) {
                mob.discard();
                continue;
            }
            if (!place(level, mob, p)) continue; // the town keeps its walls clear
            spawned++;
        }
        return spawned;
    }

    /** Animals (any mod) within the wildlife radius. */
    public static int animalsNear(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,
                new net.minecraft.world.phys.AABB(at).inflate(ANIMAL_RADIUS), a -> a.isAlive()).size();
    }

    /**
     * Tops up the biome's own animals 24 to 48 blocks from a player outside town (200+ blocks from the centre), using
     * the biome's creature list and vanilla's animal rules (grass, daylight). Returns how many spawned.
     */
    public static int tryWildlife(ServerLevel level, BlockPos center, RandomSource random) {
        if (level.dimension() != Level.OVERWORLD) return 0;
        BlockPos town = EnemySpawns.center(level.getServer());
        if (com.dominiontrademarketing.kingdomcore.rules.EnemyRings.distance(center.getX(), center.getZ(), town.getX(), town.getZ()) < ANIMAL_MIN_FROM_CENTER - 30) return 0;
        if (animalsNear(level, center) >= ANIMAL_CAP) return 0;
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            int dist = 24 + random.nextInt(25);
            int x = center.getX() + (int) Math.round(Math.cos(a) * dist);
            int z = center.getZ() + (int) Math.round(Math.sin(a) * dist);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos spot = surfaceSpot(level, x, z);
            if (spot == null) continue;
            if (Land.ownerAt(level.getServer(), level.dimension(), spot) != null) continue;
            if (com.dominiontrademarketing.kingdomcore.rules.EnemyRings.distance(x, z, town.getX(), town.getZ()) < ANIMAL_MIN_FROM_CENTER) continue;
            if (level.getNearestPlayer(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 16, false) != null) continue;
            List<MobSpawnSettings.SpawnerData> list = new ArrayList<>();
            for (MobSpawnSettings.SpawnerData d : level.getBiome(spot).value().getMobSettings().getMobs(MobCategory.CREATURE).unwrap()) {
                if (fits(d.type, level, spot, random)) list.add(d);
            }
            MobSpawnSettings.SpawnerData pick = pick(list, random);
            if (pick == null) continue;
            int n = spawnGroup(level, pick, spot, random, MAX_GROUP);
            if (n > 0) return n;
        }
        return 0;
    }

    public static BlockPos surfaceSpot(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos p = new BlockPos(x, y, z);
        if (!level.getBlockState(p.below()).isSolid() || !level.getFluidState(p).isEmpty()) return null;
        return p;
    }

    /** An open floor within 10 blocks up or down of the player's height. */
    public static BlockPos caveSpot(ServerLevel level, int x, int y0, int z) {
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
