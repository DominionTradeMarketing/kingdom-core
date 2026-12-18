package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.quest.QuestHunt;

import net.minecraft.core.BlockPos;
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

/**
 * Cave spiders live at caves: in cave tunnels and at cave mouths, ravines and pits open to the sky, so players find
 * them by walking up to any cave instead of hunting for a mineshaft spawner (play test 2026-12-18: "I can't find a
 * cave spider", "just have cave spiders spawn near caves"). Vanilla only spawns them from mineshaft spawners.
 * A player who needs them for a quest gets them sooner and more often.
 */
public final class CaveSpiders {
    private CaveSpiders() {}

    /** How often each player is checked (ticks); quest hunters every 10 s, others every 40 s. */
    static final int EVERY = 200;
    static final int QUEST_CAP = 4, CAP = 2;
    static final int MIN_DIST = 12, MAX_DIST = 40, TRIES = 24;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    public static void tick(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        if (now % 20 != 11) return;
        ServerLevel level = server.overworld();
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;
            if (player.level() != level || DungeonManager.isInRun(player.getUUID())) continue;
            boolean hunting = QuestHunt.targets(player).contains(EntityType.CAVE_SPIDER);
            Long last = LAST.get(player.getUUID());
            if (last != null && now - last < (hunting ? EVERY / 2 : EVERY * 2)) continue;
            LAST.put(player.getUUID(), now);
            spawnNear(level, player, hunting);
        }
    }

    /** Places a pair of cave spiders at a cave near the player, if there's room. Returns how many were placed. */
    static int spawnNear(ServerLevel level, ServerPlayer player, boolean hunting) {
        BlockPos at = player.blockPosition();
        if (EnemySpawns.tierAt(player.server, at) < 1) return 0;
        if (count(player) >= (hunting ? QUEST_CAP : CAP)) return 0;
        if (WildsSpawner.nearby(level, at) >= WildsSpawner.LOCAL_CAP + (hunting ? 3 : 0)) return 0;
        RandomSource random = level.getRandom();
        boolean underground = !level.canSeeSky(at.above())
                && at.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) - 8;
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            int dist = MIN_DIST + random.nextInt(MAX_DIST - MIN_DIST + 1);
            int x = at.getX() + (int) Math.round(Math.cos(a) * dist);
            int z = at.getZ() + (int) Math.round(Math.sin(a) * dist);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            BlockPos spot = underground ? WildsSpawner.caveSpot(level, x, at.getY(), z) : caveMouth(level, x, z);
            if (spot == null) continue;
            if (Land.ownerAt(player.server, level.dimension(), spot) != null) continue;
            if (level.getNearestPlayer(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 10, false) != null) continue;
            List<Mob> placed = WildsSpawner.spawnFor(level, EntityType.CAVE_SPIDER, spot, 2, random);
            if (!placed.isEmpty()) return placed.size();
        }
        return 0;
    }

    /**
     * A cave mouth in this column: an open floor that sees the sky but sits at least 4 blocks below the ground around
     * it (a pit, ravine, sinkhole or hillside opening), with a dark gap under the rim. Null if the column has none.
     */
    @Nullable
    public static BlockPos caveMouth(Level level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos floor = new BlockPos(x, y, z);
        if (!level.getBlockState(floor.below()).isSolid() || !level.getFluidState(floor).isEmpty()) return null;
        int rim = Integer.MIN_VALUE;
        for (int[] d : new int[][] {{5, 0}, {-5, 0}, {0, 5}, {0, -5}}) {
            rim = Math.max(rim, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + d[0], z + d[1]));
        }
        if (rim - y < 4) return null;
        // Under the rim there must be air beside the floor (a tunnel going in), not just a dug hole.
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            BlockPos side = floor.offset(d[0], 0, d[1]);
            if (level.getBlockState(side).isAir() && level.getBlockState(side.above()).isSolid()) return floor;
        }
        return rim - y >= 8 ? floor : null; // a deep pit or ravine counts as a cave too
    }

    private static int count(ServerPlayer player) {
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(48),
                e -> e.isAlive() && e.getType() == EntityType.CAVE_SPIDER).size();
    }
}
