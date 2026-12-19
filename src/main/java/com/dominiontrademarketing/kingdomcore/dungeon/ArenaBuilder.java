package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.List;

import com.dominiontrademarketing.kingdomcore.rules.HallDecor;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/**
 * Builds a boss arena in the dungeon dimension from an {@link ArenaTheme}: a floor with a center plaza,
 * ring and cross paths, a circle of pillars, broken walls, bushes and small trees, an edge wall
 * and scenery beyond. An invisible barrier behind the edge wall keeps players (and flying bosses) in.
 * Each run rebuilds its arena from scratch, which is the reset.
 */
public final class ArenaBuilder {
    /** Players stand at this Y. The floor is one below. */
    public static final int FLOOR_Y = 64;
    private static final int SCENERY = 14;
    /** Any arena fits in this: the biggest radius plus scenery, and the tallest barrier. Cleared every build because slots are shared. */
    private static final int MAX_REACH = 60 + SCENERY + 2;
    private static final int CLEAR_HEIGHT = 74;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final BlockPos c;
    private final int radius;
    private final ArenaTheme t;
    private final RandomSource random;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private ArenaBuilder(ServerLevel level, BlockPos center, int radius, ArenaTheme theme) {
        this.level = level;
        this.c = center;
        this.radius = radius;
        this.t = theme;
        this.random = RandomSource.create(center.asLong());
    }

    /** Space any arena can take up, for clearing entities. */
    public static AABB bounds(BlockPos center, int radius) {
        int r = Math.max(radius + SCENERY + 2, MAX_REACH);
        return new AABB(center.getX() - r, FLOOR_Y - 4, center.getZ() - r, center.getX() + r + 1, FLOOR_Y + CLEAR_HEIGHT, center.getZ() + r + 1);
    }

    public static void build(ServerLevel level, BlockPos center, int radius, String theme) {
        ArenaBuilder b = new ArenaBuilder(level, center, radius, ArenaTheme.get(theme));
        b.clear();
        b.ground();
        b.plazaAndPaths();
        b.ruins();
        b.bushesAndTrees();
        b.edgeAndBarrier();
        b.scenery();
        b.groundCover();
        if (b.t.ghastTraps) b.ghastTraps();
        // Clean up items dropped by blocks we replaced (such as an old loot chest).
        List<Entity> leftovers = level.getEntitiesOfClass(Entity.class, bounds(center, radius), e -> !(e instanceof Player));
        for (Entity e : leftovers) e.discard();
    }

    // ------------------------------------------------------------ blocks

    private void set(int dx, int y, int dz, BlockState state) {
        level.setBlock(pos.set(c.getX() + dx, y, c.getZ() + dz), state, FLAGS);
    }

    private BlockState get(int dx, int y, int dz) {
        return level.getBlockState(pos.set(c.getX() + dx, y, c.getZ() + dz));
    }

    private BlockState pick(BlockState[] states) {
        return states[random.nextInt(states.length)];
    }

    private static int d2(int dx, int dz) {
        return dx * dx + dz * dz;
    }

    /** How far the floor reaches. */
    private int floorReach() {
        return t.floating ? radius + 4 : radius + SCENERY;
    }

    // ------------------------------------------------------------ steps

    private void clear() {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -MAX_REACH; dx <= MAX_REACH; dx++) {
            for (int dz = -MAX_REACH; dz <= MAX_REACH; dz++) {
                for (int y = FLOOR_Y - 4; y < FLOOR_Y + CLEAR_HEIGHT; y++) {
                    if (!get(dx, y, dz).isAir()) set(dx, y, dz, air);
                }
            }
        }
    }

    private void ground() {
        int outer = floorReach();
        int o2 = outer * outer;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                if (d2(dx, dz) > o2) continue;
                set(dx, FLOOR_Y - 3, dz, t.base);
                set(dx, FLOOR_Y - 2, dz, t.under);
                set(dx, FLOOR_Y - 1, dz, pick(t.top));
            }
        }
        if (t.floating) {
            // The tower narrows below the top, so the floor looks like it stands on something.
            for (int depth = 1; depth <= 10; depth++) {
                int r = outer - depth;
                int r2 = r * r;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int d2 = d2(dx, dz);
                        if (d2 <= r2 && d2 > (r - 2) * (r - 2)) set(dx, FLOOR_Y - 3 - depth, dz, t.base);
                    }
                }
            }
        }
    }

    private void plazaAndPaths() {
        int pathRing = radius * 45 / 100;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int d2 = d2(dx, dz);
                double d = Math.sqrt(d2);
                if (d <= 8) {
                    set(dx, FLOOR_Y - 1, dz, d >= 7 ? t.plazaEdge : pick(t.plaza));
                } else if (Math.abs(d - pathRing) <= 1.2 || ((Math.abs(dx) <= 1 || Math.abs(dz) <= 1) && d < radius - 2)) {
                    // A ring path and four paths out from the plaza. Some stones are missing.
                    if (random.nextInt(6) != 0) set(dx, FLOOR_Y - 1, dz, pick(t.path));
                }
            }
        }
    }

    private void ruins() {
        // Eight pillars in a ring, some broken, with lights at their feet.
        int ring = radius * 64 / 100;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            int px = (int) Math.round(Math.cos(a) * ring);
            int pz = (int) Math.round(Math.sin(a) * ring);
            for (int bx = -1; bx <= 1; bx++) {
                for (int bz = -1; bz <= 1; bz++) {
                    set(px + bx, FLOOR_Y - 1, pz + bz, t.pillarBase);
                    if ((bx != 0 || bz != 0) && random.nextInt(3) == 0) set(px + bx, FLOOR_Y, pz + bz, pick(t.pillarSlabs));
                }
            }
            boolean broken = i % 3 == 1;
            int height = broken ? 2 + random.nextInt(2) : 5 + random.nextInt(3);
            for (int y = 0; y < height; y++) {
                int roll = random.nextInt(4);
                set(px, FLOOR_Y + y, pz, roll == 0 ? t.pillarAlt : roll == 1 && broken ? t.pillarBroken : t.pillar);
            }
            if (!broken && t.pillarHead != null) {
                BlockState faced = t.pillarHead.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                        ? t.pillarHead.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.getNearest(-px, 0, -pz))
                        : t.pillarHead;
                set(px, FLOOR_Y + height, pz, faced);
            }
            Direction out = Direction.getNearest(px, 0, pz);
            set(px + out.getStepX(), FLOOR_Y, pz + out.getStepZ(), t.light);
            if (t.wallLight != null) {
                Direction in = out.getOpposite();
                BlockState fly = t.wallLight.hasProperty(BlockStateProperties.FACING) ? t.wallLight.setValue(BlockStateProperties.FACING, in) : t.wallLight;
                set(px + in.getStepX(), FLOOR_Y + 2, pz + in.getStepZ(), fly);
            }
        }

        // Broken walls in arcs between the pillars and the edge.
        int wallRing = radius * 82 / 100;
        for (int arc = 0; arc < 6; arc++) {
            double start = arc * Math.PI / 3 + 0.25;
            for (double a = start; a < start + 0.42; a += 0.5 / wallRing) {
                int wx = (int) Math.round(Math.cos(a) * wallRing);
                int wz = (int) Math.round(Math.sin(a) * wallRing);
                if (!get(wx, FLOOR_Y, wz).isAir()) continue;
                int h = 1 + random.nextInt(3);
                for (int y = 0; y < h; y++) set(wx, FLOOR_Y + y, wz, pick(t.wall));
                if (random.nextInt(4) == 0) set(wx, FLOOR_Y + h, wz, t.wallSlab);
                if (t.wallCarpet != null && random.nextInt(5) == 0) set(wx, FLOOR_Y + h, wz, t.wallCarpet);
            }
        }
    }

    private void bushesAndTrees() {
        if (t.bush != null) {
            for (int i = 0; i < 6; i++) {
                double a = i * Math.PI / 3 + Math.PI / 6;
                int r = 12 + random.nextInt(3);
                blob((int) Math.round(Math.cos(a) * r), FLOOR_Y, (int) Math.round(Math.sin(a) * r), 1 + random.nextInt(2), t.bush);
            }
        }
        if (t.smallTreeLog != null) {
            int ring = radius * 64 / 100;
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2 + Math.PI / 4 + 0.35;
                tree((int) Math.round(Math.cos(a) * (ring - 4)), (int) Math.round(Math.sin(a) * (ring - 4)), 4 + random.nextInt(2), 2,
                        t.smallTreeLog, t.smallTreeLeaves);
            }
        }
    }

    private void edgeAndBarrier() {
        BlockState barrier = Blocks.BARRIER.defaultBlockState();
        int r2 = radius * radius;
        int edgeOuter = (radius + 2) * (radius + 2);
        int barrierOuter = (radius + 3) * (radius + 3);
        int reach = radius + 3;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int d2 = d2(dx, dz);
                if (d2 > r2 && d2 <= edgeOuter) {
                    int h = t.edgeHeight + random.nextInt(2);
                    for (int y = 0; y < h; y++) set(dx, FLOOR_Y + y, dz, t.edge);
                    if (t.edgeTop != null && random.nextInt(3) == 0) set(dx, FLOOR_Y + h, dz, t.edgeTop);
                } else if (d2 > edgeOuter && d2 <= barrierOuter) {
                    for (int y = 0; y < t.barrierHeight; y++) set(dx, FLOOR_Y + y, dz, barrier);
                }
            }
        }
    }

    private void scenery() {
        if (t.scenery == ArenaTheme.Scenery.NONE || t.floating) return;
        int count = t.scenery == ArenaTheme.Scenery.ICE_SPIKES ? 26 : 34;
        for (int i = 0; i < count; i++) {
            double a = i * 2 * Math.PI / count + random.nextDouble() * 0.12;
            int r = radius + 6 + random.nextInt(SCENERY - 8);
            int x = (int) Math.round(Math.cos(a) * r);
            int z = (int) Math.round(Math.sin(a) * r);
            int kind = random.nextInt(t.sceneryLogs.length);
            BlockState log = t.sceneryLogs[kind];
            BlockState leaves = t.sceneryLeaves[kind];
            switch (t.scenery) {
                case ICE_SPIKES -> spike(x, z, 10 + random.nextInt(12), log);
                case MUSHROOMS -> mushroom(x, z, 6 + random.nextInt(5), log, leaves);
                default -> {
                    if (leaves == null) spike(x, z, 6 + random.nextInt(6), log);
                    else tree(x, z, 8 + random.nextInt(6), 3 + random.nextInt(2), log, leaves);
                }
            }
        }
        if (t.magmaPools) {
            BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
            for (int i = 0; i < 12; i++) {
                double a = random.nextDouble() * 2 * Math.PI;
                int r = radius + 5 + random.nextInt(SCENERY - 6);
                int px = (int) Math.round(Math.cos(a) * r);
                int pz = (int) Math.round(Math.sin(a) * r);
                int size = 1 + random.nextInt(2);
                for (int bx = -size; bx <= size; bx++) {
                    for (int bz = -size; bz <= size; bz++) {
                        if (d2(bx, bz) <= size * size + 1 && get(px + bx, FLOOR_Y, pz + bz).isAir()) set(px + bx, FLOOR_Y - 1, pz + bz, magma);
                    }
                }
            }
        }
    }

    private void groundCover() {
        if (t.plants.length == 0) return;
        int outer = floorReach();
        int o2 = outer * outer;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = d2(dx, dz);
                if (d2 > o2 || d2 < 100) continue;
                if (!get(dx, FLOOR_Y, dz).isAir()) continue;
                // Nothing on the fighting floor, a thin fringe at the arena's edge, thicker scenery outside
                // (person 2026-12-18: too much random stuff on dungeon floors).
                int chance = HallDecor.arenaPlantPercent(d2, radius);
                if (chance == 0 || random.nextInt(100) >= chance) continue;
                BlockState plant = pick(t.plants);
                if (plant.is(Blocks.COBWEB) && d2 <= radius * radius) continue; // webs in a fight are no fun
                pos.set(c.getX() + dx, FLOOR_Y, c.getZ() + dz);
                if (plant.canSurvive(level, pos)) level.setBlock(pos, plant, FLAGS);
            }
        }
    }

    /**
     * Four Twilight Forest ghast traps on the ring path. Killing the Ur-Ghast's little ghasts next to them charges them
     * up; flipping the lever on top then fires the trap at the Ur-Ghast.
     */
    private void ghastTraps() {
        BlockState trap = ArenaTheme.tf("ghast_trap", Blocks.REDSTONE_LAMP);
        int ring = radius * 45 / 100;
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2 + Math.PI / 4;
            int x = (int) Math.round(Math.cos(a) * ring);
            int z = (int) Math.round(Math.sin(a) * ring);
            set(x, FLOOR_Y - 1, z, trap);
            for (Direction d : Direction.Plane.HORIZONTAL) set(x + d.getStepX(), FLOOR_Y - 1, z + d.getStepZ(), t.plazaEdge);
            // A charged trap only fires with a redstone signal, and nobody can place blocks in the dungeon: a lever on top.
            set(x, FLOOR_Y, z, Blocks.LEVER.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR)
                    .setValue(net.minecraft.world.level.block.LeverBlock.FACING, Direction.NORTH));
        }
    }

    // ------------------------------------------------------------ shapes

    private void tree(int x, int z, int height, int crown, BlockState log, @javax.annotation.Nullable BlockState leaves) {
        for (int y = 0; y < height; y++) set(x, FLOOR_Y + y, z, log);
        if (leaves == null) {
            // A bare, dead tree: a couple of short branches.
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (random.nextInt(2) == 0) set(x + d.getStepX(), FLOOR_Y + height - 2 - random.nextInt(2), z + d.getStepZ(), log);
            }
            return;
        }
        blob(x, FLOOR_Y + height - 1, z, crown, leaves);
        set(x, FLOOR_Y + height - 1, z, log);
    }

    /** A tapering spike (ice spikes, dead stumps). */
    private void spike(int x, int z, int height, BlockState block) {
        for (int y = 0; y < height; y++) {
            int r = y < height / 3 ? 1 : 0;
            for (int bx = -r; bx <= r; bx++) {
                for (int bz = -r; bz <= r; bz++) {
                    if (r == 1 && Math.abs(bx) + Math.abs(bz) == 2) continue;
                    set(x + bx, FLOOR_Y + y, z + bz, block);
                }
            }
        }
    }

    /** A giant mushroom: a stem and a flat, wide cap. */
    private void mushroom(int x, int z, int height, BlockState stem, BlockState cap) {
        for (int y = 0; y < height; y++) set(x, FLOOR_Y + y, z, stem);
        int r = 2 + random.nextInt(2);
        for (int bx = -r; bx <= r; bx++) {
            for (int bz = -r; bz <= r; bz++) {
                if (d2(bx, bz) > r * r + 1) continue;
                set(x + bx, FLOOR_Y + height, z + bz, cap);
                if (d2(bx, bz) >= r * r - 1) set(x + bx, FLOOR_Y + height - 1, z + bz, cap);
            }
        }
    }

    private void blob(int x, int y, int z, int r, BlockState leaves) {
        for (int bx = -r; bx <= r; bx++) {
            for (int by = -r; by <= r; by++) {
                for (int bz = -r; bz <= r; bz++) {
                    double d = Math.sqrt(bx * bx + by * by * 1.6 + bz * bz);
                    if (d > r + 0.4 || (d > r - 0.6 && random.nextInt(3) == 0)) continue;
                    if (y + by < FLOOR_Y) continue;
                    if (get(x + bx, y + by, z + bz).isAir()) set(x + bx, y + by, z + bz, leaves);
                }
            }
        }
    }
}
