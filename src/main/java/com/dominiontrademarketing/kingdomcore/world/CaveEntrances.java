package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Marked cave entrances: a lit stone stairway from the surface down into a real cave, with lamp posts and a fence
 * on each side of the cut, and a timber portal (posts, beam, hanging lanterns) where it goes under the ground, then a
 * timber support with a lantern every few steps. It is only built where it reaches a cave within {@link #MAX_STEPS}
 * steps, so every entrance leads somewhere. Caves otherwise never reach the surface (Tectonic stops them ~12 blocks
 * down and carvers are off), so these are the way in.
 * <p>
 * New land gets them from world generation ({@link EntranceFeature}, about one chunk in {@link #CHANCE} tries).
 * Land made before this gets them from {@link RavineFill} as its chunks load.
 */
public final class CaveEntrances {
    /** One chunk in CHANCE tries for an entrance (tries fail when there is no cave close enough below). */
    public static final int CHANCE = 5;
    /** Longest stairway: one block down per step, so this is also the deepest it goes. Fits inside a 3x3 chunk area. */
    static final int MAX_STEPS = 19;
    /** Shortest stairway: the cave must be at least this deep, so the entrance is a real way down. */
    static final int MIN_STEPS = 7;

    /** Where a player stands outside the entrance, facing in ({@code dir}), and how many steps it goes down. */
    public record Entrance(BlockPos outside, Direction dir, int steps) {
        @Override
        public String toString() {
            return outside.getX() + " " + outside.getY() + " " + outside.getZ() + " " + dir.getStepX() + " " + dir.getStepZ() + " " + steps;
        }
    }

    /** Entrances built since the server started (world generation threads add, the main thread reads). */
    static final Queue<Entrance> PLACED = new ConcurrentLinkedQueue<>();

    private CaveEntrances() {}

    /** World generation: tries one entrance in the chunk being decorated. */
    public static final class EntranceFeature extends Feature<NoneFeatureConfiguration> {
        public EntranceFeature() {
            super(NoneFeatureConfiguration.CODEC);
        }

        @Override
        public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
            WorldGenLevel level = ctx.level();
            if (!level.getLevel().dimension().equals(Level.OVERWORLD)) return false;
            ChunkPos cp = new ChunkPos(ctx.origin());
            // decoration may write one chunk out from the chunk being decorated
            Entrance e = CaveEntrances.place(level, cp, ctx.random(), Heightmap.Types.OCEAN_FLOOR_WG,
                    p -> Math.abs((p.getX() >> 4) - cp.x) <= 1 && Math.abs((p.getZ() >> 4) - cp.z) <= 1);
            if (e != null) PLACED.add(e);
            return e != null;
        }
    }

    /** All entrances built since the server started. */
    public static List<Entrance> placed() {
        return new ArrayList<>(PLACED);
    }

    /**
     * Tries to build one entrance starting near the middle of the chunk. {@code canTouch} says which blocks may be read
     * and changed (loaded, not protected). Returns the entrance, or null when there is no good spot (water, steep, no
     * cave close below, someone's blocks in the way).
     */
    @Nullable
    public static Entrance place(WorldGenLevel level, ChunkPos cp, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        int sx = cp.getMinBlockX() + 6 + rnd.nextInt(4), sz = cp.getMinBlockZ() + 6 + rnd.nextInt(4);
        BlockPos start = new BlockPos(sx, 0, sz);
        if (!canTouch.test(start)) return null;
        int gy = level.getHeight(hm, sx, sz) - 1;
        if (gy <= level.getSeaLevel() + 1) return null; // beaches, rivers, oceans
        BlockPos ground = new BlockPos(sx, gy, sz);
        BlockState top = level.getBlockState(ground);
        if (!top.getFluidState().isEmpty() || !level.getFluidState(ground.above()).isEmpty() || !top.isSolid()) return null;
        if (top.is(BlockTags.LEAVES) || top.is(BlockTags.LOGS) || RavineFill.playerMade(top, false)) return null;
        // fairly flat ground, so the lamp posts and the cut look right
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = ground.relative(d, 3);
            if (!canTouch.test(p) || Math.abs(level.getHeight(hm, p.getX(), p.getZ()) - 1 - gy) > 2) return null;
        }
        List<Direction> dirs = new ArrayList<>(Direction.Plane.HORIZONTAL.stream().toList());
        net.minecraft.Util.shuffle(dirs, rnd);
        Direction best = null;
        int bestEnd = Integer.MAX_VALUE;
        for (Direction d : dirs) {
            int end = plan(level, sx, gy, sz, d, hm, canTouch);
            if (end > 0 && end < bestEnd) {
                bestEnd = end;
                best = d;
            }
        }
        if (best == null) return null;
        build(level, sx, gy, sz, best, bestEnd, rnd, hm, canTouch);
        return new Entrance(new BlockPos(sx, gy + 1, sz).relative(best, -2), best, bestEnd);
    }

    /** Block at step {@code i} along {@code d}, {@code w} to the side, at height {@code y}. */
    private static BlockPos.MutableBlockPos at(BlockPos.MutableBlockPos m, int sx, int sz, Direction d, int i, int w, int y) {
        Direction side = d.getClockWise();
        return m.set(sx + d.getStepX() * i + side.getStepX() * w, y, sz + d.getStepZ() * i + side.getStepZ() * w);
    }

    private static int surface(WorldGenLevel level, Heightmap.Types hm, BlockPos p, Predicate<BlockPos> canTouch) {
        return canTouch.test(p) ? level.getHeight(hm, p.getX(), p.getZ()) - 1 : Integer.MIN_VALUE;
    }

    /** The step where the stairway meets a cave, or -1 when it can't be built in this direction. */
    private static int plan(WorldGenLevel level, int sx, int gy, int sz, Direction d, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = -3; i <= MAX_STEPS; i++) {
            int fy = gy - Math.max(i, 0);
            // the stairway's slice and its walls: no water or lava to flood it, nothing anyone built or a dungeon
            for (int w = -2; w <= 2; w++) {
                for (int y = fy - 1; y <= fy + 5; y++) {
                    at(m, sx, sz, d, i, w, y);
                    if (!canTouch.test(m)) return -1;
                    BlockState st = level.getBlockState(m);
                    if (!st.getFluidState().isEmpty() || RavineFill.playerMade(st, false)) return -1;
                    // no tree trunk in the way above ground (cutting one leaves a floating tree)
                    if (y > gy && Math.abs(w) <= 1 && st.is(BlockTags.LOGS)) return -1;
                }
            }
            if (i >= MIN_STEPS && caveAhead(level, sx, sz, d, i, fy, hm, canTouch)) return i;
        }
        return -1;
    }

    /** A real cave just past step {@code i}: enough open air, deep under the ground, no water. */
    private static boolean caveAhead(WorldGenLevel level, int sx, int sz, Direction d, int i, int fy, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int air = 0;
        for (int j = i + 1; j <= i + 3; j++) {
            for (int w = -1; w <= 1; w++) {
                at(m, sx, sz, d, j, w, 0);
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE) return false;
                for (int y = fy - 2; y <= fy + 3; y++) {
                    at(m, sx, sz, d, j, w, y);
                    BlockState st = level.getBlockState(m);
                    if (!st.getFluidState().isEmpty()) return false;
                    if (st.isAir() && y < surf - 5) air++;
                }
            }
        }
        return air >= 12;
    }

    private static void set(WorldGenLevel level, BlockPos p, BlockState st) {
        level.setBlock(p, st, Block.UPDATE_CLIENTS);
    }

    private static void build(WorldGenLevel level, int sx, int gy, int sz, Direction d, int end, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Direction up = d.getOpposite();
        Direction.Axis across = d.getClockWise().getAxis();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState post = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
        BlockState beam = Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, across);
        BlockState hanging = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
        BlockState standing = Blocks.LANTERN.defaultBlockState();
        BlockState fence = Blocks.SPRUCE_FENCE.defaultBlockState();

        // where the stairway first goes under solid ground: the timber portal
        int portal = -1;
        for (int i = 1; i <= end && portal < 0; i++) {
            int fy = gy - i;
            boolean roofed = true;
            for (int w = -1; w <= 1; w++) {
                BlockState st = level.getBlockState(at(m, sx, sz, d, i, w, fy + 5));
                if (!st.isSolid()) roofed = false;
            }
            if (roofed) portal = i;
        }
        if (portal < 0) portal = Math.min(4, end);

        for (int i = -1; i <= end + 1; i++) {
            int fy = gy - Math.max(i, 0);
            for (int w = -1; w <= 1; w++) {
                // floor: a worn path outside, then stone brick stairs from ground level down (some mossy), so walking back up needs no jump
                at(m, sx, sz, d, i, w, fy);
                if (i < 0) {
                    BlockState g = level.getBlockState(m);
                    if (g.is(Blocks.GRASS_BLOCK) || g.is(Blocks.DIRT) || g.is(Blocks.COARSE_DIRT) || g.is(Blocks.PODZOL)) set(level, m, Blocks.DIRT_PATH.defaultBlockState());
                    else if (!g.isSolid()) set(level, m, Blocks.COARSE_DIRT.defaultBlockState());
                } else if (i <= end) {
                    Block stairs = rnd.nextInt(4) == 0 ? Blocks.MOSSY_STONE_BRICK_STAIRS : Blocks.STONE_BRICK_STAIRS;
                    set(level, m, stairs.defaultBlockState().setValue(StairBlock.FACING, up).setValue(StairBlock.HALF, Half.BOTTOM));
                }
                // under the floor: solid
                at(m, sx, sz, d, i, w, fy - 1);
                BlockState under = level.getBlockState(m);
                if (!under.isSolid() || under.getBlock() instanceof FallingBlock) set(level, m, under.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState());
                // head room: four blocks clear (grass, flowers, snow and leaves too, outside)
                for (int y = fy + 1; y <= fy + 4; y++) {
                    at(m, sx, sz, d, i, w, y);
                    BlockState st = level.getBlockState(m);
                    if (!st.isAir()) set(level, m, air);
                }
                // ceiling: no sand or gravel falling in
                at(m, sx, sz, d, i, w, fy + 5);
                BlockState roof = level.getBlockState(m);
                if (roof.getBlock() instanceof FallingBlock) set(level, m, roof.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState());
            }
            // side walls: no sand or gravel falling in either
            for (int w : new int[] {-2, 2}) {
                for (int y = fy; y <= fy + 4; y++) {
                    at(m, sx, sz, d, i, w, y);
                    BlockState st = level.getBlockState(m);
                    if (st.getBlock() instanceof FallingBlock) set(level, m, st.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState());
                }
            }
        }

        // the timber portal and a support every 5 steps after it, each with a hanging lantern
        for (int i = portal; i <= end; i += 5) {
            int fy = gy - i;
            for (int w : new int[] {-2, 2}) {
                for (int y = fy + 1; y <= fy + 4; y++) set(level, at(m, sx, sz, d, i, w, y), post);
            }
            for (int w = i == portal ? -2 : -1; w <= (i == portal ? 2 : 1); w++) set(level, at(m, sx, sz, d, i, w, fy + 5), beam);
            if (i == portal) {
                set(level, at(m, sx, sz, d, i, -1, fy + 4), hanging);
                set(level, at(m, sx, sz, d, i, 1, fy + 4), hanging);
            } else {
                set(level, at(m, sx, sz, d, i, 0, fy + 4), hanging);
            }
        }
        // light where the stairway opens into the cave
        at(m, sx, sz, d, end, 0, gy - end + 5);
        if (level.getBlockState(m).isSolid()) set(level, at(m, sx, sz, d, end, 0, gy - end + 4), hanging);

        // a fence along both sides of the cut, so nobody walks off the edge into it
        for (int i = 2; i < portal; i++) {
            for (int w : new int[] {-2, 2}) {
                at(m, sx, sz, d, i, w, 0);
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE || surf < gy - 1 || surf > gy + 1) continue;
                at(m, sx, sz, d, i, w, surf + 1);
                if (level.getBlockState(m).canBeReplaced()) set(level, m, fence);
            }
        }
        // two lamp posts either side of the way in
        for (int w : new int[] {-2, 2}) {
            at(m, sx, sz, d, -2, w, 0);
            int surf = surface(level, hm, m, canTouch);
            if (surf == Integer.MIN_VALUE || Math.abs(surf - gy) > 1) continue;
            BlockPos base = at(m, sx, sz, d, -2, w, surf + 1).immutable();
            if (!level.getBlockState(base).canBeReplaced() || !level.getBlockState(base.above()).canBeReplaced()
                    || !level.getBlockState(base.above(2)).canBeReplaced()) continue;
            set(level, base, fence);
            set(level, base.above(), fence);
            set(level, base.above(2), standing);
        }
    }
}
