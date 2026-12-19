package com.dominiontrademarketing.kingdomcore.quest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.enemy.WildsSpawner;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestProgress;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * Quest hunts without the wandering (play test 2026-12-17: "killed 5 spiders, got 1 eye, then it was day, no
 * direction"). For every unfinished kill objective, and every hand-in objective with a {@code from} creature:
 * <ul>
 * <li><b>Tracker:</b> the nearest one within {@link #SEARCH} blocks is what the HUD arrow points at, and prey
 * within {@link #GLOW_RANGE} blocks gets a yellow marker over its head (this player's screen only). Too near town for that creature's tier, the arrow points straight out to its lands instead.</li>
 * <li><b>Hunt helper:</b> out in the wilds, when fewer than {@link #WANT_NEAR} are around, a small pack is placed
 * 22 to 40 blocks away (same ring, light and cave rules as natural spawns, any biome), at most every 20 seconds.</li>
 * </ul>
 * Draft numbers, tuned in play testing.
 */
public final class QuestHunt {
    /** How far the HUD tracker looks for prey. */
    public static final int SEARCH = 96;
    /**
     * Prey this close gets a yellow marker over its head on the hunter's screen only (play test 2026-12-17: the old
     * glow effect showed for everyone, so a mate's quest prey lit up for the person).
     */
    public static final int GLOW_RANGE = 40;
    public static final int MAX_MARKED = 16;
    /** The helper adds a pack when fewer than this many of the prey are within {@link #NEAR} blocks. */
    public static final int WANT_NEAR = 2;
    public static final int NEAR = 48;
    /** No helper pack while this many of our enemies are already near (don't bury the player). */
    public static final int LOCAL_CAP = 7;
    public static final int HELP_PERIOD = 100;
    /** Ticks between helper packs for one player. */
    public static final long HELP_COOLDOWN = 400;
    private static final int MIN_DIST = 22, MAX_DIST = 40, TRIES = 16;

    /** Where the nearest prey was at the last scan, per player and creature (refreshed every second). */
    private static final Map<UUID, Map<EntityType<?>, BlockPos>> NEAREST = new HashMap<>();
    private static final Map<UUID, Long> LAST_HELP = new HashMap<>();
    /** When each remembered prey was last actually seen (game time), so the arrow doesn't flicker away. */
    private static final Map<UUID, Map<EntityType<?>, Long>> SEEN_AT = new HashMap<>();
    /** Ticks the arrow keeps pointing where prey was last seen after it drops out of sight (play test: the line flipped back and forth). */
    public static final long STICKY = 200;
    /** Entity ids of this player's quest prey nearby, for the yellow markers (sent in the HUD sync). */
    private static final Map<UUID, List<Integer>> MARKED = new HashMap<>();

    public static List<Integer> marked(ServerPlayer player) {
        return MARKED.getOrDefault(player.getUUID(), List.of());
    }

    private QuestHunt() {}

    @Nullable
    public static EntityType<?> type(String id) {
        if (id == null || id.isEmpty()) return null;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
    }

    /** The creatures this player still needs to hunt, across all active quests. */
    public static Set<EntityType<?>> targets(ServerPlayer player) {
        Set<EntityType<?>> out = new LinkedHashSet<>();
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        for (Map.Entry<String, int[]> e : record.activeQuests.entrySet()) {
            QuestDefinition quest = Definitions.quests().get(e.getKey());
            if (quest == null) continue;
            QuestProgress progress = new QuestProgress(e.getValue());
            for (int i = 0; i < quest.objectives().size(); i++) {
                QuestDefinition.Objective o = quest.objectives().get(i);
                EntityType<?> type = type(o.hunt());
                if (type == null) continue;
                if (QuestManager.have(player, o, progress.count(i)) < o.count()) out.add(type);
            }
        }
        return out;
    }

    /**
     * Everything the spawner and the hunt helper favour for this player: quest prey, plus the enemies that drop a
     * part their next gear pieces still need (npc/GearPath.prey). The HUD arrow and markers stay quest-only.
     */
    public static Set<EntityType<?>> prey(ServerPlayer player) {
        Set<EntityType<?>> out = targets(player);
        out.addAll(com.dominiontrademarketing.kingdomcore.npc.GearPath.prey(player));
        return out;
    }

    /** The nearest living {@code type} within {@code range} blocks of the player, or null. */
    @Nullable
    public static LivingEntity nearest(ServerPlayer player, EntityType<?> type, double range) {
        AABB box = player.getBoundingBox().inflate(range);
        LivingEntity best = null;
        double bestD = range * range;
        for (LivingEntity e : player.serverLevel().getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && e.getType() == type)) {
            double d = e.distanceToSqr(player);
            if (d <= bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /** Where the nearest prey of this kind was at the last scan (null if none in range). */
    @Nullable
    public static BlockPos lastSeen(ServerPlayer player, EntityType<?> type) {
        Map<EntityType<?>, BlockPos> m = NEAREST.get(player.getUUID());
        return m == null ? null : m.get(type);
    }

    /**
     * A point in the lands where {@code tier} starts, straight out from town through the player (a bit past the
     * ring's edge so the arrow ends where the creatures are).
     */
    public static BlockPos outward(ServerLevel level, BlockPos from, int tier) {
        BlockPos c = EnemySpawns.center(level.getServer());
        double dx = from.getX() - c.getX(), dz = from.getZ() - c.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1) {
            dx = 0;
            dz = 1;
            len = 1;
        }
        double r = EnemyRings.start(tier) + 40;
        int x = c.getX() + (int) Math.round(dx / len * r);
        int z = c.getZ() + (int) Math.round(dz / len * r);
        int y = level.hasChunk(x >> 4, z >> 4) ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : from.getY();
        return new BlockPos(x, y, z);
    }

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % 20 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) scan(player);
        }
        if (t % HELP_PERIOD == HELP_PERIOD / 2) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) help(player);
        }
    }

    public static void forget(UUID player) {
        NEAREST.remove(player);
        LAST_HELP.remove(player);
        SEEN_AT.remove(player);
        MARKED.remove(player);
    }

    /** Remembers the nearest prey for the HUD and makes close prey glow. */
    public static void scan(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive()) {
            NEAREST.remove(player.getUUID());
            MARKED.remove(player.getUUID());
            return;
        }
        Set<EntityType<?>> targets = targets(player);
        if (targets.isEmpty()) {
            NEAREST.remove(player.getUUID());
            MARKED.remove(player.getUUID());
            return;
        }
        Map<EntityType<?>, BlockPos> seen = new HashMap<>();
        List<Integer> marked = new ArrayList<>();
        Map<EntityType<?>, BlockPos> before = NEAREST.getOrDefault(player.getUUID(), Map.of());
        Map<EntityType<?>, Long> at = SEEN_AT.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        long now = player.serverLevel().getGameTime();
        for (EntityType<?> type : targets) {
            LivingEntity prey = nearest(player, type, SEARCH);
            if (prey == null) {
                // keep pointing where one was a moment ago, until the helper brings more (no flicker back to the hint)
                BlockPos last = before.get(type);
                Long when = at.get(type);
                if (last != null && when != null && now - when < STICKY && last.distSqr(player.blockPosition()) > 9) seen.put(type, last);
                continue;
            }
            at.put(type, now);
            seen.put(type, prey.blockPosition());
            // Prey close by gets a yellow marker over its head, on this player's screen only (client/QuestMarkers).
            AABB box = player.getBoundingBox().inflate(GLOW_RANGE);
            for (LivingEntity e : player.serverLevel().getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && e.getType() == type)) {
                if (marked.size() < MAX_MARKED) marked.add(e.getId());
            }
        }
        NEAREST.put(player.getUUID(), seen);
        MARKED.put(player.getUUID(), List.copyOf(marked));
    }

    /** Brings a small pack of the player's prey near, out in the wilds, when there's little around. */
    static void help(ServerPlayer player) {
        if (player.isSpectator() || player.isCreative() || !player.isAlive()) return;
        if (player.level().dimension() != Level.OVERWORLD || DungeonManager.isInRun(player.getUUID())) return;
        ServerLevel level = player.serverLevel();
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        long now = level.getGameTime();
        Long last = LAST_HELP.get(player.getUUID());
        if (last != null && now - last < HELP_COOLDOWN) return;
        BlockPos at = player.blockPosition();
        int tier = EnemySpawns.tierAt(player.server, at);
        if (tier < 1) return;
        if (WildsSpawner.nearby(level, at) >= LOCAL_CAP) return;
        boolean underground = !level.canSeeSky(at.above())
                && at.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) - 8;
        List<EntityType<?>> wanted = new ArrayList<>();
        Set<EntityType<?>> quest = targets(player);
        for (EntityType<?> type : prey(player)) {
            EnemySpawns.SpawnInfo info = EnemySpawns.info(type);
            if (info == null) {
                // Plain animals (cows for leather): any wild land, on the surface (quest/QuestWhere.huntable).
                if (!QuestWhere.huntable(type) || underground) continue;
            } else {
                if (info.tier() > tier) continue;
                if (info.caves() && (!underground || at.getY() > info.maxY())) continue;
            }
            if (countNear(player, type) >= WANT_NEAR) continue;
            wanted.add(type);
        }
        if (wanted.isEmpty()) return;
        RandomSource random = level.getRandom();
        // Random order; a kind that can't live at a spot (a Gloom Slime on open ground by day) gives way to the next.
        java.util.Collections.shuffle(wanted, new java.util.Random(random.nextLong()));
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            int dist = MIN_DIST + random.nextInt(MAX_DIST - MIN_DIST + 1);
            int x = at.getX() + (int) Math.round(Math.cos(a) * dist);
            int z = at.getZ() + (int) Math.round(Math.sin(a) * dist);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos spot = underground ? WildsSpawner.caveSpot(level, x, at.getY(), z) : WildsSpawner.surfaceSpot(level, x, z);
            if (spot == null) continue;
            if (Land.ownerAt(player.server, level.dimension(), spot) != null) continue;
            if (level.getNearestPlayer(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 16, false) != null) continue;
            for (EntityType<?> type : wanted) {
                EnemySpawns.SpawnInfo info = EnemySpawns.info(type);
                int size = info != null && info.tier() >= 3 ? 1 + random.nextInt(2) : 2 + random.nextInt(2);
                List<Mob> placed = WildsSpawner.spawnFor(level, type, spot, size, random);
                if (placed.isEmpty()) continue;
                LAST_HELP.put(player.getUUID(), now);
                String name = type.getDescription().getString();
                String count = placed.size() > 1 ? placed.size() + " " : "";
                // Gear prey has no quest arrow: say why it matters instead.
                player.displayClientMessage(Component.literal(quest.contains(type)
                        ? "Prey spotted: " + count + name + " nearby. Follow the arrow!"
                        : count + name + " nearby: it drops a part for your next gear.").withStyle(ChatFormatting.GOLD), true);
                return;
            }
        }
    }

    private static int countNear(ServerPlayer player, EntityType<?> type) {
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(NEAR),
                e -> e.isAlive() && e.getType() == type).size();
    }
}
