package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
 * Marked cave entrances: a lit stone stairway from the surface down into a real cave. Outside: a worn path, two lamp
 * posts and a fence along both sides of the cut. Where it goes under the ground: a timber portal (posts, beam, two
 * hanging lanterns), then a timber support with a lantern every 5 steps. When no cave is close enough for one straight
 * flight, the stairway turns back on itself at a lit landing (a switchback) and carries on down, so it reaches caves
 * about 50 blocks deep. It is only built where it really reaches a cave, so every entrance leads somewhere. Caves
 * otherwise never reach the surface (Tectonic stops them ~12-24 blocks down and carvers are off), so these are the
 * way in. Walking in and out needs no jumping (stairs all the way).
 * <p>
 * New land gets them from world generation ({@link EntranceFeature}, about one chunk in {@link #CHANCE} tries).
 * Land made before this gets them from {@link RavineFill} as its chunks load.
 */
public final class CaveEntrances {
    /** One chunk in CHANCE tries for an entrance (tries fail when there is no cave close enough below). */
    public static final int CHANCE = 5;
    /** Shortest stairway: the cave must be at least this deep, so the entrance is a real way down. */
    static final int MIN_STEPS = 7;
    /** One straight flight, one block down per step. Fits a 3x3 chunk area with the start near the middle. */
    static final int STRAIGHT_MAX = 19;
    /** Switchbacks: first flight lengths tried, landing length, sideways gap between the flights, longest second flight. */
    static final int[] FIRST_FLIGHTS = {18, 12};
    static final int LANDING = 3, GAP = 4, SECOND_MAX = 32;
    /** No entrance this close to the town centre: the outskirts ring belongs to the town (same gap as the wild sites). */
    static final int TOWN_GAP = 320;
    /**
     * No entrance within this many blocks of another (person 2026-12-18 20:37 UTC: "Way too many of these cave
     * entrances"): a marked entrance is a landmark you look for, about one per 200 blocks, not one on every hill.
     * Old land's extra ones are closed up again ({@link #remove}).
     */
    public static final int GAP_BETWEEN = 192;
    /** Every entrance known (the {@link EntranceBook}'s and those just built), for the gap rule on any thread. */
    static final Set<Long> KNOWN = ConcurrentHashMap.newKeySet();

    /** Whether another known entrance lies within {@link #GAP_BETWEEN} of {@code x z} (one at {@code self} doesn't count). */
    public static boolean crowded(int x, int z, @Nullable BlockPos self) {
        long own = self == null ? Long.MIN_VALUE : self.asLong();
        for (long l : KNOWN) {
            if (l == own) continue;
            int dx = BlockPos.getX(l) - x, dz = BlockPos.getZ(l) - z;
            if (Math.abs(dx) < GAP_BETWEEN && Math.abs(dz) < GAP_BETWEEN && dx * dx + dz * dz < GAP_BETWEEN * GAP_BETWEEN) return true;
        }
        return false;
    }

    /**
     * Where a player stands outside the entrance, facing in ({@code dir}), and the first flight's steps. For a
     * switchback, {@code turn} is the way along the landing and {@code steps2} the second flight (walked facing back
     * the way you came); otherwise {@code steps2} is 0.
     */
    public record Entrance(BlockPos outside, Direction dir, int steps, Direction turn, int steps2) {
        public int depth() {
            return steps + steps2;
        }

        @Override
        public String toString() {
            return outside.getX() + " " + outside.getY() + " " + outside.getZ() + " " + dir.getStepX() + " " + dir.getStepZ() + " " + steps
                    + " " + turn.getStepX() + " " + turn.getStepZ() + " " + steps2;
        }
    }

    /** Entrances built since the server started (world generation threads add, the main thread reads). */
    static final Queue<Entrance> PLACED = new ConcurrentLinkedQueue<>();
    /** Built but not yet written into the {@link EntranceBook} (that happens on the main thread). */
    static final Queue<Entrance> UNSAVED = new ConcurrentLinkedQueue<>();
    /** Why tries failed, for /kingdom admin ravines and the self test. */
    static final AtomicLong NO_GROUND = new AtomicLong(), STEEP = new AtomicLong(), NO_CAVE = new AtomicLong(), NEAR_SITE = new AtomicLong();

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
            if (e != null) {
                PLACED.add(e);
                UNSAVED.add(e);
            }
            return e != null;
        }
    }

    /** All entrances built since the server started. */
    public static List<Entrance> placed() {
        return new ArrayList<>(PLACED);
    }

    public static String failures() {
        return "tries that failed: " + NO_GROUND.get() + " water/no ground, " + STEEP.get() + " too steep, " + NO_CAVE.get() + " no cave in reach, " + NEAR_SITE.get() + " by a site";
    }

    // ------------------------------------------------------------------ the shape

    private static final int OUTSIDE = 0, STAIRS = 1, LANDING_FLOOR = 2;

    /**
     * One slice across the stairway: step {@code i} along {@code d}, from {@code wFrom} to {@code wTo} to the
     * {@code side}, floor at {@code fy}. {@code walk} is the way you walk down it (null on the landing).
     */
    private record Slice(int i, int wFrom, int wTo, int fy, @Nullable Direction walk, int kind) {}

    /** A planned stairway: first flight {@code a} steps along {@code d}; {@code b} > 0 adds a landing and a flight back. */
    private record Route(Direction d, Direction side, int a, int b) {
        List<Slice> slices(int gy) {
            List<Slice> out = new ArrayList<>();
            for (int i = -3; i < 0; i++) out.add(new Slice(i, -1, 1, gy, d, OUTSIDE));
            for (int i = 0; i <= a; i++) out.add(new Slice(i, -1, 1, gy - i, d, STAIRS));
            if (b > 0) {
                // the landing sits half a step under the first flight's last stair and level with the high side of
                // the second flight's first one, so you walk on and off it both ways without a jump (a landing level
                // with the first flight left a full block up from the second flight: play test 2026-12-18)
                for (int i = a + 1; i <= a + LANDING; i++) out.add(new Slice(i, -1, GAP + 1, gy - a - 1, null, LANDING_FLOOR));
                for (int k = 1; k <= b; k++) out.add(new Slice(a + 1 - k, GAP - 1, GAP + 1, gy - a - k, d.getOpposite(), STAIRS));
            }
            return out;
        }

        int depth() {
            return a + b;
        }
    }

    /**
     * Tries to build one entrance starting near the middle of the chunk. {@code canTouch} says which blocks may be read
     * and changed (loaded, not protected). Returns the entrance, or null when there is no good spot (water, steep, no
     * cave in reach, someone's blocks in the way).
     */
    @Nullable
    public static Entrance place(WorldGenLevel level, ChunkPos cp, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        return place(level, cp, rnd, hm, canTouch, false);
    }

    /** {@code anyDistance}: build even within {@link #GAP_BETWEEN} of another (the admin command, which asks for one here). */
    @Nullable
    public static Entrance place(WorldGenLevel level, ChunkPos cp, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch, boolean anyDistance) {
        int sx = cp.getMinBlockX() + 6 + rnd.nextInt(4), sz = cp.getMinBlockZ() + 6 + rnd.nextInt(4);
        BlockPos start = new BlockPos(sx, 0, sz);
        if (!canTouch.test(start)) return null;
        if (level.getServer() != null) {
            BlockPos town = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.center(level.getServer());
            if (Math.hypot(sx - town.getX(), sz - town.getZ()) < TOWN_GAP) return null;
        }
        if (!anyDistance && crowded(sx, sz, null)) return null;
        // never beside a wild site, a village or any other surface structure (person 2026-12-19 05:46 UTC: one dug into
        // the slope under the Fallen Keep, -3727 256 -3342)
        if (nearStructure(level, start, 1)) {
            NEAR_SITE.incrementAndGet();
            return null;
        }
        int gy = level.getHeight(hm, sx, sz) - 1;
        BlockPos ground = new BlockPos(sx, gy, sz);
        BlockState top = level.getBlockState(ground);
        if (gy <= level.getSeaLevel() + 1 || !top.getFluidState().isEmpty() || !level.getFluidState(ground.above()).isEmpty() || !top.isSolid()
                || top.is(BlockTags.LEAVES) || top.is(BlockTags.LOGS) || RavineFill.playerMade(top, false)) {
            NO_GROUND.incrementAndGet();
            return null;
        }
        // fairly flat ground, so the lamp posts and the cut look right
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = ground.relative(d, 3);
            if (!canTouch.test(p) || Math.abs(level.getHeight(hm, p.getX(), p.getZ()) - 1 - gy) > 3) {
                STEEP.incrementAndGet();
                return null;
            }
        }
        List<Direction> dirs = new ArrayList<>(Direction.Plane.HORIZONTAL.stream().toList());
        net.minecraft.Util.shuffle(dirs, rnd);
        Route best = null;
        // one straight flight if a cave is close enough
        for (Direction d : dirs) {
            Route r = straight(level, sx, gy, sz, d, hm, canTouch);
            if (r != null && (best == null || r.depth() < best.depth())) best = r;
        }
        // else a switchback, turning either way
        if (best == null) {
            for (Direction d : dirs) {
                for (Direction side : new Direction[] {d.getClockWise(), d.getCounterClockWise()}) {
                    for (int a : FIRST_FLIGHTS) {
                        Route r = switchback(level, sx, gy, sz, d, side, a, hm, canTouch);
                        if (r != null && (best == null || r.depth() < best.depth())) best = r;
                        if (r != null) break;
                    }
                }
            }
        }
        if (best == null) {
            NO_CAVE.incrementAndGet();
            return null;
        }
        Entrance made = new Entrance(new BlockPos(sx, gy + 1, sz).relative(best.d(), -2), best.d(), best.a(), best.side(), best.b());
        // claimed before building: two chunks generating at once must not both get one
        if ((!anyDistance && crowded(sx, sz, null)) || !KNOWN.add(made.outside().asLong())) return null;
        build(level, sx, gy, sz, best, rnd, hm, canTouch);
        return made;
    }

    /**
     * A built entrance whose stairway walls stand out of the land: the ground just outside the lining is lower than the
     * step's roof (or the mouth) beside at least three steps of the first flight. Those were built on slopes before the
     * check in {@link #clear} and get closed up. Returns where, or null when it sits in the ground.
     */
    @Nullable
    public static String exposed(net.minecraft.world.level.LevelReader level, Entrance e) {
        Direction d = e.dir(), side = e.steps2() > 0 ? e.turn() : d.getClockWise();
        int sx = e.outside().getX() + d.getStepX() * 2, sz = e.outside().getZ() + d.getStepZ() * 2, gy = e.outside().getY() - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int bare = 0;
        BlockPos first = null;
        for (Slice s : new Route(d, side, e.steps(), e.steps2()).slices(gy)) {
            if (s.kind() != STAIRS || s.walk() != d) continue;
            for (int w : new int[] {s.wFrom() - 2, s.wTo() + 2}) {
                at(m, sx, sz, d, side, s.i(), w, 0);
                if (!level.hasChunkAt(m)) return null;
                int surf = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, m.getX(), m.getZ()) - 1;
                if (surf < Math.min(gy, s.fy() + 4) - 2) {
                    bare++;
                    if (first == null) first = m.atY(surf).immutable();
                }
            }
        }
        return bare >= 3 ? bare + " columns beside the stairs lower than the stairway, first at " + first.toShortString() : null;
    }

    /**
     * A surface structure (wild site, village, ruin) reaches into the chunk holding {@code p} or one within
     * {@code chunks} of it. Reads the chunks' structure references, so it works in world generation (where only loaded
     * neighbours are read) and on the main thread alike.
     */
    public static boolean nearStructure(net.minecraft.world.level.LevelReader level, BlockPos p, int chunks) {
        int cx = p.getX() >> 4, cz = p.getZ() >> 4;
        for (int dx = -chunks; dx <= chunks; dx++) {
            for (int dz = -chunks; dz <= chunks; dz++) {
                net.minecraft.world.level.chunk.ChunkAccess c = level.getChunk(cx + dx, cz + dz,
                        net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_REFERENCES, false);
                if (c == null) continue;
                for (var e : c.getAllReferences().entrySet()) {
                    if (!e.getValue().isEmpty()
                            && e.getKey().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES) return true;
                }
            }
        }
        return false;
    }

    /** Block at step {@code i} along {@code d}, {@code w} toward {@code side}, at height {@code y}. */
    private static BlockPos.MutableBlockPos at(BlockPos.MutableBlockPos m, int sx, int sz, Direction d, Direction side, int i, int w, int y) {
        return m.set(sx + d.getStepX() * i + side.getStepX() * w, y, sz + d.getStepZ() * i + side.getStepZ() * w);
    }

    private static int surface(WorldGenLevel level, Heightmap.Types hm, BlockPos p, Predicate<BlockPos> canTouch) {
        return canTouch.test(p) ? level.getHeight(hm, p.getX(), p.getZ()) - 1 : Integer.MIN_VALUE;
    }

    /**
     * The slice and its walls can be dug: in reach, no water or lava, nothing anyone built, no tree trunk above ground,
     * and the ground beside each step stands at least as high as the step's roof (or the mouth): on a slope falling
     * away beside or along the stairs, the walls stood up out of the hillside (person 2026-12-19 05:17 UTC, screenshot
     * at -3859 143 -2406).
     */
    private static boolean clear(WorldGenLevel level, int sx, int sz, Direction d, Direction side, Slice s, int gy, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        if (s.kind() == STAIRS) {
            for (int w : new int[] {s.wFrom() - 1, s.wTo() + 1}) {
                int surf = surface(level, hm, at(m, sx, sz, d, side, s.i(), w, 0), canTouch);
                if (surf == Integer.MIN_VALUE) return false;
                if (surf < Math.min(gy, s.fy() + 4) - 1) {
                    STEEP.incrementAndGet();
                    return false;
                }
            }
        }
        for (int w = s.wFrom() - 1; w <= s.wTo() + 1; w++) {
            for (int y = s.fy() - 1; y <= s.fy() + 5; y++) {
                at(m, sx, sz, d, side, s.i(), w, y);
                if (!canTouch.test(m)) return false;
                BlockState st = level.getBlockState(m);
                if (!st.getFluidState().isEmpty() || RavineFill.playerMade(st, false)) return false;
                // cutting a trunk leaves a floating tree
                if (y > gy && w >= s.wFrom() && w <= s.wTo() && st.is(BlockTags.LOGS)) return false;
            }
        }
        return true;
    }

    @Nullable
    private static Route straight(WorldGenLevel level, int sx, int gy, int sz, Direction d, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        Direction side = d.getClockWise();
        for (Slice s : new Route(d, side, STRAIGHT_MAX, 0).slices(gy)) {
            if (!clear(level, sx, sz, d, side, s, gy, hm, canTouch)) return null;
            if (s.kind() == STAIRS && s.i() >= MIN_STEPS && caveAhead(level, sx, sz, d, side, s, d, hm, canTouch)) return new Route(d, side, s.i(), 0);
        }
        return null;
    }

    @Nullable
    private static Route switchback(WorldGenLevel level, int sx, int gy, int sz, Direction d, Direction side, int a, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        List<Slice> all = new Route(d, side, a, SECOND_MAX).slices(gy);
        int k = 0;
        for (Slice s : all) {
            if (!clear(level, sx, sz, d, side, s, gy, hm, canTouch)) return null;
            boolean second = s.kind() == STAIRS && s.walk() != d;
            if (second) {
                k++;
                if (k >= 3 && caveAhead(level, sx, sz, d, side, s, d.getOpposite(), hm, canTouch)) return new Route(d, side, a, k);
            }
        }
        return null;
    }

    /** A real cave just past this slice in the way you walk: enough open air, deep under the ground, no water. */
    private static boolean caveAhead(WorldGenLevel level, int sx, int sz, Direction d, Direction side, Slice s, Direction walk, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int step = walk == d ? 1 : -1;
        int air = 0;
        for (int j = 1; j <= 3; j++) {
            for (int w = s.wFrom(); w <= s.wTo(); w++) {
                at(m, sx, sz, d, side, s.i() + step * j, w, 0);
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE) return false;
                for (int y = s.fy() - 2; y <= s.fy() + 3; y++) {
                    at(m, sx, sz, d, side, s.i() + step * j, w, y);
                    BlockState st = level.getBlockState(m);
                    if (!st.getFluidState().isEmpty()) return false;
                    if (st.isAir() && y < surf - 5) air++;
                }
            }
        }
        return air >= 12;
    }

    // ------------------------------------------------------------------ building

    private static void set(WorldGenLevel level, BlockPos p, BlockState st) {
        level.setBlock(p, st, Block.UPDATE_CLIENTS);
    }

    private static BlockState solidFor(BlockState was) {
        return was.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    /**
     * What the tunnel walls are lined with: stone bricks with moss and cracks and a little cobble near the top, the
     * deepslate kinds down deep (like a real mine entrance build: one stone family, worn, not a mix of everything).
     */
    static BlockState lining(RandomSource rnd, int y) {
        int r = rnd.nextInt(100);
        if (y < 0) {
            return (r < 40 ? Blocks.COBBLED_DEEPSLATE : r < 70 ? Blocks.DEEPSLATE_BRICKS : r < 85 ? Blocks.CRACKED_DEEPSLATE_BRICKS : Blocks.DEEPSLATE_TILES)
                    .defaultBlockState();
        }
        return (r < 45 ? Blocks.STONE_BRICKS : r < 65 ? Blocks.MOSSY_STONE_BRICKS : r < 80 ? Blocks.CRACKED_STONE_BRICKS : r < 90 ? Blocks.COBBLESTONE
                : Blocks.MOSSY_COBBLESTONE).defaultBlockState();
    }

    /** Natural ground (or a hole) that the lining may replace: not ore, not anything built, no water or lava. */
    static boolean linable(BlockState st) {
        if (!st.getFluidState().isEmpty() || RavineFill.playerMade(st, false)) return false;
        if (st.is(net.neoforged.neoforge.common.Tags.Blocks.ORES) || st.is(BlockTags.LOGS) || st.is(Blocks.BEDROCK)) return false;
        return st.isAir() || st.is(BlockTags.DIRT) || st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(BlockTags.SAND) || st.is(Blocks.GRAVEL)
                || st.is(Blocks.CLAY) || st.is(BlockTags.TERRACOTTA) || st.is(Blocks.DRIPSTONE_BLOCK) || st.is(Blocks.CALCITE)
                || st.is(Blocks.POINTED_DRIPSTONE) || st.is(Blocks.MOSS_BLOCK) || st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.PACKED_ICE)
                || st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE) || st.getBlock() instanceof FallingBlock;
    }

    /**
     * Lines the walls and roof of the flights and the landing where they are under the ground (the top block of the
     * ground is left, so the cut still meets the grass), and the landing's far wall.
     */
    private static void lineWalls(WorldGenLevel level, int sx, int gy, int sz, Route r, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Direction d = r.d(), side = r.side();
        for (Slice s : r.slices(gy)) {
            if (s.kind() == OUTSIDE) continue;
            int fy = s.fy();
            for (int w = s.wFrom() - 1; w <= s.wTo() + 1; w++) {
                boolean wall = w < s.wFrom() || w > s.wTo();
                at(m, sx, sz, d, side, s.i(), w, 0);
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE) continue;
                // walls up to the grass and the face over the tunnel mouth too: where the cut is deeper than the
                // tunnel is high, bare dirt showed above the lining (person 2026-12-19, -4332 69 -1623). Above the
                // tunnel's own height only ground is replaced, never air (a cave above stays a cave).
                int from = wall ? fy : fy + 5, to = fy + 10;
                for (int y = from; y <= Math.min(to, surf - 1); y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    BlockState was = level.getBlockState(m);
                    if (y > (wall ? fy + 4 : fy + 5) && was.isAir()) continue;
                    if (linable(was)) set(level, m, lining(rnd, y));
                }
            }
        }
        if (r.b() > 0) {
            for (int w = -1; w <= GAP + 1; w++) {
                at(m, sx, sz, d, side, r.a() + LANDING + 1, w, 0);
                if (!canTouch.test(m)) continue;
                for (int y = gy - r.a() - 1; y <= gy - r.a() + 4; y++) {
                    at(m, sx, sz, d, side, r.a() + LANDING + 1, w, y);
                    if (linable(level.getBlockState(m))) set(level, m, lining(rnd, y));
                }
            }
        }
    }

    /**
     * Gives an entrance built before the lined look its lined walls (nothing else changes: stairs, supports and
     * lanterns are already there, and anything a player put in it is left alone). Returns false if it isn't one.
     */
    public static boolean restyle(WorldGenLevel level, Entrance e) {
        Direction d = e.dir();
        int sx = e.outside().getX() + d.getStepX() * 2, sz = e.outside().getZ() + d.getStepZ() * 2, gy = e.outside().getY() - 1;
        Direction side = e.steps2() > 0 ? e.turn() : d.getClockWise();
        Route r = new Route(d, side, e.steps(), e.steps2());
        RandomSource rnd = RandomSource.create(e.outside().asLong());
        lineWalls(level, sx, gy, sz, r, rnd, Heightmap.Types.OCEAN_FLOOR, p -> true);
        return true;
    }

    /** A block the entrance builder itself sets (so closing one up never takes anything else). */
    private static boolean ours(BlockState st) {
        return entranceStair(st) || st.is(Blocks.STONE_BRICKS) || st.is(Blocks.MOSSY_STONE_BRICKS) || st.is(Blocks.CRACKED_STONE_BRICKS)
                || st.is(Blocks.COBBLESTONE) || st.is(Blocks.MOSSY_COBBLESTONE) || st.is(Blocks.COBBLED_DEEPSLATE) || st.is(Blocks.DEEPSLATE_BRICKS)
                || st.is(Blocks.CRACKED_DEEPSLATE_BRICKS) || st.is(Blocks.DEEPSLATE_TILES) || st.is(Blocks.STRIPPED_SPRUCE_LOG)
                || st.is(Blocks.SPRUCE_LOG) || st.is(Blocks.SPRUCE_FENCE) || st.is(Blocks.LANTERN) || st.is(Blocks.DIRT_PATH);
    }

    /**
     * Closes an entrance up again: the stairway is filled back in (stone below, earth and the ground's own top block
     * where it was an open cut), the path in front goes back to grass, and the lamp posts, fences and timber go. Only
     * air, plants and the entrance's own blocks are replaced, in loaded land. The cave it led to is untouched.
     * Returns the blocks changed.
     */
    public static int remove(ServerLevel level, Entrance e) {
        Direction d = e.dir();
        int sx = e.outside().getX() + d.getStepX() * 2, sz = e.outside().getZ() + d.getStepZ() * 2, gy = e.outside().getY() - 1;
        Direction side = e.steps2() > 0 ? e.turn() : d.getClockWise();
        Route r = new Route(d, side, e.steps(), e.steps2());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        int changed = 0;
        for (Slice s : r.slices(gy)) {
            int fy = s.fy();
            boolean first = s.walk() == d && s.kind() != OUTSIDE;
            // the ground beside the cut: what the filled cut is made level with, and topped like
            int ref = fy + 5;
            BlockState topLike = Blocks.GRASS_BLOCK.defaultBlockState();
            if (first) {
                ref = Integer.MAX_VALUE;
                for (int w : new int[] {s.wFrom() - 3, s.wTo() + 3}) {
                    at(m, sx, sz, d, side, s.i(), w, 0);
                    if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) continue;
                    int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, m.getX(), m.getZ()) - 1;
                    if (h < ref) {
                        ref = h;
                        BlockState top = level.getBlockState(m.setY(h));
                        if (top.isSolid() && !ours(top) && !RavineFill.playerMade(top, false) && !top.is(BlockTags.LOGS)) topLike = top;
                    }
                }
                // deeper than that it is a tunnel, not a cut: stone, like the flights below
                if (ref > fy + 8) first = false;
                ref = first ? Math.max(fy, Math.min(ref, gy + 3)) : fy + 5;
            }
            for (int w = s.wFrom() - 2; w <= s.wTo() + 2; w++) {
                at(m, sx, sz, d, side, s.i(), w, 0);
                if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) continue;
                boolean edge = w < s.wFrom() - 1 || w > s.wTo() + 1;
                if (s.kind() == OUTSIDE || edge) {
                    // the worn path, the lamp posts and the fences along the cut
                    for (int y = Math.min(fy, gy - 2); y <= gy + 4; y++) {
                        at(m, sx, sz, d, side, s.i(), w, y);
                        BlockState st = level.getBlockState(m);
                        if (st.is(Blocks.DIRT_PATH)) {
                            level.setBlock(m, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                            changed++;
                        } else if (st.is(Blocks.SPRUCE_FENCE) || (st.is(Blocks.LANTERN) && level.getBlockState(m.below()).is(Blocks.SPRUCE_FENCE))) {
                            // top down would leave a lantern in the air: take the lantern above a fence with it
                            if (level.getBlockState(m.above()).is(Blocks.LANTERN)) level.setBlock(m.above(), air, Block.UPDATE_CLIENTS);
                            level.setBlock(m, air, Block.UPDATE_CLIENTS);
                            changed++;
                        }
                    }
                    continue;
                }
                for (int y = fy; y <= ref; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    BlockState st = level.getBlockState(m);
                    if (!st.getFluidState().isEmpty() || !(st.isAir() || ours(st) || st.canBeReplaced())) continue;
                    BlockState fill;
                    if (first && y == ref && level.canSeeSky(m.above())) fill = topLike;
                    else if (first && y > ref - 3) fill = topLike.is(BlockTags.SAND) || topLike.is(BlockTags.BASE_STONE_OVERWORLD) ? topLike : Blocks.DIRT.defaultBlockState();
                    else fill = (y < 0 ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
                    level.setBlock(m, fill, Block.UPDATE_CLIENTS);
                    changed++;
                }
                // timber and lanterns of the portal that stand above the ground beside the cut
                for (int y = ref + 1; y <= fy + 5; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    if (ours(level.getBlockState(m))) {
                        level.setBlock(m, air, Block.UPDATE_CLIENTS);
                        changed++;
                    }
                }
            }
        }
        changed += tidy(level, sx, sz, d, side, e.steps());
        forget(e.outside());
        return changed;
    }

    /**
     * Last pass of {@link #remove}: no trace of the entrance left in sight. Over the mouth, the forecourt and the cut,
     * any of the entrance's blocks (lining bricks, path, the forecourt's coarse dirt) in the top few blocks of the
     * ground, or open to the air at a side, becomes the land's own: its top block on top, dirt below. A 2026-12-19 play
     * test picture of a closed entrance still showed the forecourt's coarse dirt and a brick of the face over the mouth.
     */
    private static int tidy(ServerLevel level, int sx, int sz, Direction d, Direction side, int steps) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        int changed = 0;
        // first the timber, fences and lanterns standing on the ground (lamp posts, portal), so the ground's top is
        // read below them; their footings are dealt with next
        int gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx - d.getStepX() * 2, sz - d.getStepZ() * 2) - 1;
        for (int i = -4; i <= steps + 1; i++) {
            for (int w = -4; w <= 4; w++) {
                at(m, sx, sz, d, side, i, w, 0);
                if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) continue;
                for (int y = gy - 6; y <= gy + 8; y++) {
                    m.setY(y);
                    BlockState st = level.getBlockState(m);
                    if (st.is(Blocks.STRIPPED_SPRUCE_LOG) || st.is(Blocks.SPRUCE_FENCE) || st.is(Blocks.LANTERN)
                            || (st.is(Blocks.SPRUCE_LOG) && Math.abs(w) <= 2)) {
                        if (level.canSeeSky(m) || !level.getBlockState(m.above()).isSolid()) {
                            level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                            changed++;
                        }
                    }
                }
            }
        }
        for (int i = -4; i <= steps + 1; i++) {
            for (int w = -4; w <= 4; w++) {
                at(m, sx, sz, d, side, i, w, 0);
                if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, m.getX(), m.getZ()) - 1;
                BlockState topLike = landTop(level, m.getX(), m.getZ());
                for (int y = top; y >= top - 4; y--) {
                    m.setY(y);
                    BlockState st = level.getBlockState(m);
                    // bricks and cobble only over the cut itself (a mossy boulder beside it stays)
                    boolean trace = (Math.abs(w) <= 2 && ours(st)) || st.is(Blocks.COARSE_DIRT) || st.is(Blocks.DIRT_PATH)
                            // bare earth on top where a lamp post stood or the cut was filled (the 2026-12-19 picture's dirt squares)
                            || (y == top && (st.is(Blocks.DIRT) || st.is(Blocks.ROOTED_DIRT) || st.is(Blocks.PODZOL) || st.is(Blocks.MUD)) && !topLike.is(st.getBlock()));
                    if (!trace) continue;
                    boolean open = y == top;
                    for (Direction h : Direction.Plane.HORIZONTAL) {
                        if (!level.getBlockState(n.setWithOffset(m, h)).isSolid()) open = true;
                    }
                    if (!open && y < top - 2) continue;
                    BlockState fill = y == top ? topLike : topLike.is(BlockTags.SAND) || topLike.is(BlockTags.BASE_STONE_OVERWORLD) ? topLike : Blocks.DIRT.defaultBlockState();
                    if (st.is(Blocks.LANTERN) || st.is(Blocks.SPRUCE_FENCE)) fill = Blocks.AIR.defaultBlockState();
                    level.setBlock(m, fill, Block.UPDATE_CLIENTS);
                    changed++;
                }
            }
        }
        return changed;
    }

    /** The land's own top block near a column (grass, snow, sand...), looked up a few blocks around it. */
    private static BlockState landTop(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int r = 5; r <= 9; r += 2) {
            for (int[] o : new int[][] {{r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
                q.set(x + o[0], 0, z + o[1]);
                if (!level.hasChunk(q.getX() >> 4, q.getZ() >> 4)) continue;
                q.setY(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, q.getX(), q.getZ()) - 1);
                BlockState t = level.getBlockState(q);
                if (t.isSolid() && !ours(t) && !t.is(Blocks.COARSE_DIRT) && !t.is(Blocks.DIRT_PATH) && !t.is(Blocks.DIRT) && !RavineFill.playerMade(t, false)
                        && !t.is(BlockTags.LOGS) && !t.is(BlockTags.LEAVES)) return t;
            }
        }
        return Blocks.GRASS_BLOCK.defaultBlockState();
    }

    /** Takes a closed-up entrance off the lists (the book forgets it on the main thread: {@link EntranceBook#forget}). */
    static void forget(BlockPos outside) {
        KNOWN.remove(outside.asLong());
        PLACED.removeIf(p -> p.outside().equals(outside));
        UNSAVED.removeIf(p -> p.outside().equals(outside));
    }

    private static boolean entranceStair(BlockState st) {
        return st.is(Blocks.STONE_BRICK_STAIRS) || st.is(Blocks.MOSSY_STONE_BRICK_STAIRS);
    }

    /**
     * Works out the entrance a stair block belongs to (for one that lost its lamp posts): climbs the run of entrance
     * stairs up to the top step, finds the middle of the three-wide flight, then reads it as {@link #infer} does. Null
     * unless at least {@link #MIN_STEPS} steps go down in a straight run, three wide, with lined or earthen walls (a
     * village or ruin staircase is left alone).
     */
    @Nullable
    public static Entrance inferFromStair(net.minecraft.world.level.LevelReader level, BlockPos stair) {
        BlockState st = level.getBlockState(stair);
        if (!entranceStair(st) || !st.hasProperty(StairBlock.FACING)) return null;
        Direction d = st.getValue(StairBlock.FACING).getOpposite(); // the way down
        BlockPos top = stair;
        for (int i = 0; i < STRAIGHT_MAX + SECOND_MAX + 4 && entranceStair(level.getBlockState(top.relative(d.getOpposite()).above())); i++) {
            top = top.relative(d.getOpposite()).above();
        }
        Direction cw = d.getClockWise();
        // the middle column has a step on both sides
        BlockPos mid = null;
        for (int w = -1; w <= 1 && mid == null; w++) {
            BlockPos c = top.relative(cw, w);
            if (entranceStair(level.getBlockState(c)) && entranceStair(level.getBlockState(c.relative(cw))) && entranceStair(level.getBlockState(c.relative(cw, -1)))) mid = c;
        }
        if (mid == null) return null;
        int run = 0;
        while (run < STRAIGHT_MAX + 2 && entranceStair(level.getBlockState(mid.relative(d, run + 1).below(run + 1)))) run++;
        if (run + 1 < MIN_STEPS) return null;
        BlockPos lamp = mid.relative(d, -2).relative(cw, 2).above(3);
        Entrance e = infer(level, lamp);
        return e != null && e.dir() == d && e.steps() + 1 >= MIN_STEPS ? e : null;
    }

    /**
     * Works out the entrance a lamp post belongs to, from the blocks: {@code lamp} is the lantern on top of the post
     * (two spruce fences under it). Null if it isn't an entrance's lamp post.
     */
    @Nullable
    public static Entrance infer(net.minecraft.world.level.LevelReader level, BlockPos lamp) {
        BlockPos base = lamp.below(2);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            Direction cw = d.getClockWise();
            for (int sign : new int[] {1, -1}) {
                // the post stands at step -2, two blocks to one side of the path's middle
                BlockPos mid = base.relative(cw, -2 * sign);
                BlockPos step0 = mid.relative(d, 2);
                for (int dy = -3; dy <= 1; dy++) {
                    BlockPos s0 = step0.above(dy - 1);
                    if (!entranceStair(level.getBlockState(s0)) || !entranceStair(level.getBlockState(s0.relative(d).below()))) continue;
                    int gy = s0.getY();
                    int a = 0;
                    while (a < STRAIGHT_MAX + 2 && entranceStair(level.getBlockState(step0.relative(d, a + 1).atY(gy - a - 1)))) a++;
                    BlockPos outside = new BlockPos(mid.getX(), gy + 1, mid.getZ());
                    // a switchback: stairs back the other way, GAP to one side, under the landing
                    for (Direction turn : new Direction[] {cw, cw.getOpposite()}) {
                        int b = 0;
                        while (b < SECOND_MAX + 2 && entranceStair(level.getBlockState(step0.relative(d, a - b).relative(turn, GAP).atY(gy - a - b - 1)))) b++;
                        if (b > 0) return new Entrance(outside, d, a, turn, b);
                    }
                    return new Entrance(outside, d, a, cw, 0);
                }
            }
        }
        return null;
    }

    private static void build(WorldGenLevel level, int sx, int gy, int sz, Route r, RandomSource rnd, Heightmap.Types hm, Predicate<BlockPos> canTouch) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Direction d = r.d(), side = r.side();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState post = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
        BlockState hanging = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
        BlockState fence = Blocks.SPRUCE_FENCE.defaultBlockState();
        List<Slice> slices = r.slices(gy);

        // where the first flight first goes under solid ground: the timber portal
        int portal = -1;
        for (Slice s : slices) {
            if (s.kind() != STAIRS || s.walk() != d || s.i() < 1) continue;
            boolean roofed = true;
            for (int w = -1; w <= 1; w++) if (!level.getBlockState(at(m, sx, sz, d, side, s.i(), w, s.fy() + 5)).isSolid()) roofed = false;
            if (roofed) {
                portal = s.i();
                break;
            }
        }
        if (portal < 0) portal = Math.min(4, r.a());

        // no powder snow in or around the way in: on snowy peaks the ground in front of the mouth was powder snow, you
        // sank two blocks into it and froze to half speed (play test 2026-12-18 at 968 179 9: "speed 0.050")
        for (Slice s : slices) {
            for (int w = s.wFrom() - 2; w <= s.wTo() + 2; w++) {
                for (int y = s.fy() - 3; y <= s.fy() + 5; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    if (canTouch.test(m) && level.getBlockState(m).is(Blocks.POWDER_SNOW)) set(level, m, Blocks.SNOW_BLOCK.defaultBlockState());
                }
            }
        }
        for (int i = -5; i <= -4; i++) {
            for (int w = -3; w <= 3; w++) {
                for (int y = gy - 3; y <= gy + 2; y++) {
                    at(m, sx, sz, d, side, i, w, y);
                    if (canTouch.test(m) && level.getBlockState(m).is(Blocks.POWDER_SNOW)) set(level, m, Blocks.SNOW_BLOCK.defaultBlockState());
                }
            }
        }
        for (Slice s : slices) {
            // the three rows in front of the mouth are built too (a level, clear forecourt): left as they were, they
            // could be a ledge, powder snow or a snow bank you can't walk through (play tests 2026-12-18 at 968 179 9)
            int fy = s.fy();
            for (int w = s.wFrom(); w <= s.wTo(); w++) {
                // floor: a worn path outside, stone brick stairs from ground level down (some mossy), a brick landing
                at(m, sx, sz, d, side, s.i(), w, fy);
                if (s.kind() == OUTSIDE) {
                    BlockState g = level.getBlockState(m);
                    if (g.is(Blocks.GRASS_BLOCK) || g.is(Blocks.DIRT) || g.is(Blocks.COARSE_DIRT) || g.is(Blocks.PODZOL)) set(level, m, Blocks.DIRT_PATH.defaultBlockState());
                    else if (g.is(Blocks.POWDER_SNOW)) set(level, m, Blocks.SNOW_BLOCK.defaultBlockState());
                    else if (!g.isSolid()) set(level, m, Blocks.COARSE_DIRT.defaultBlockState());
                } else if (s.kind() == STAIRS) {
                    Block stairs = rnd.nextInt(4) == 0 ? Blocks.MOSSY_STONE_BRICK_STAIRS : Blocks.STONE_BRICK_STAIRS;
                    set(level, m, stairs.defaultBlockState().setValue(StairBlock.FACING, s.walk().getOpposite()).setValue(StairBlock.HALF, Half.BOTTOM));
                } else {
                    set(level, m, (rnd.nextInt(4) == 0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS).defaultBlockState());
                }
                // under the floor: solid, nothing that falls
                at(m, sx, sz, d, side, s.i(), w, fy - 1);
                BlockState under = level.getBlockState(m);
                if (!under.isSolid() || under.getBlock() instanceof FallingBlock) set(level, m, solidFor(under));
                // head room: four blocks clear
                for (int y = fy + 1; y <= fy + 4; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    if (!level.getBlockState(m).isAir()) set(level, m, air);
                }
                // ceiling: no sand or gravel falling in
                at(m, sx, sz, d, side, s.i(), w, fy + 5);
                BlockState roof = level.getBlockState(m);
                if (roof.getBlock() instanceof FallingBlock) set(level, m, solidFor(roof));
            }
            // side walls: underground they are solid (no gaps into other caves or the other flight), nothing that falls
            for (int w : new int[] {s.wFrom() - 1, s.wTo() + 1}) {
                at(m, sx, sz, d, side, s.i(), w, 0);
                int surf = surface(level, hm, m, canTouch);
                for (int y = fy; y <= fy + 4; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    BlockState st = level.getBlockState(m);
                    if (st.getBlock() instanceof FallingBlock || (st.isAir() && y < surf - 1)) set(level, m, solidFor(st));
                }
            }
        }
        // no powder snow in or around the way in: on snowy peaks the ground in front of the mouth was powder snow, you
        // sank two blocks into it and froze to half speed (play test 2026-12-18 at 968 179 9: "speed 0.050")
        for (Slice s : slices) {
            for (int w = s.wFrom() - 2; w <= s.wTo() + 2; w++) {
                for (int y = s.fy() - 3; y <= s.fy() + 5; y++) {
                    at(m, sx, sz, d, side, s.i(), w, y);
                    if (canTouch.test(m) && level.getBlockState(m).is(Blocks.POWDER_SNOW)) set(level, m, Blocks.SNOW_BLOCK.defaultBlockState());
                }
            }
        }
        for (int i = -5; i <= -4; i++) {
            for (int w = -3; w <= 3; w++) {
                for (int y = gy - 3; y <= gy + 2; y++) {
                    at(m, sx, sz, d, side, i, w, y);
                    if (canTouch.test(m) && level.getBlockState(m).is(Blocks.POWDER_SNOW)) set(level, m, Blocks.SNOW_BLOCK.defaultBlockState());
                }
            }
        }
        // a lined tunnel, not raw dirt (person 2026-12-18 09:47 UTC on a dirt-walled landing: "What the hell is this?")
        lineWalls(level, sx, gy, sz, r, rnd, hm, canTouch);
        // the far wall of the landing, and a lantern over its middle
        if (r.b() > 0) {
            for (int w = -1; w <= GAP + 1; w++) {
                for (int y = gy - r.a() - 1; y <= gy - r.a() + 3; y++) {
                    at(m, sx, sz, d, side, r.a() + LANDING + 1, w, y);
                    if (!canTouch.test(m)) continue;
                    BlockState st = level.getBlockState(m);
                    if (st.isAir() || st.getBlock() instanceof FallingBlock) set(level, m, solidFor(st));
                }
            }
            at(m, sx, sz, d, side, r.a() + 2, GAP / 2, gy - r.a() + 4);
            if (level.getBlockState(m).isSolid()) set(level, at(m, sx, sz, d, side, r.a() + 2, GAP / 2, gy - r.a() + 3), hanging);
        }

        // the timber portal and a support every 5 steps on each flight, each with a hanging lantern
        BlockState beam = Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, side.getAxis());
        for (Slice s : slices) {
            if (s.kind() != STAIRS) continue;
            boolean first = s.walk() == d;
            int n = first ? s.i() - portal : r.a() + 1 - s.i(); // steps past the portal / down the second flight
            if (first ? (n < 0 || n % 5 != 0) : (n < 3 || (n - 3) % 5 != 0)) continue;
            int fy = s.fy(), c = (s.wFrom() + s.wTo()) / 2;
            for (int w : new int[] {s.wFrom() - 1, s.wTo() + 1}) {
                for (int y = fy + 1; y <= fy + 4; y++) set(level, at(m, sx, sz, d, side, s.i(), w, y), post);
            }
            boolean wide = first && s.i() == portal;
            for (int w = s.wFrom() - (wide ? 1 : 0); w <= s.wTo() + (wide ? 1 : 0); w++) set(level, at(m, sx, sz, d, side, s.i(), w, fy + 5), beam);
            if (wide) {
                set(level, at(m, sx, sz, d, side, s.i(), s.wFrom(), fy + 4), hanging);
                set(level, at(m, sx, sz, d, side, s.i(), s.wTo(), fy + 4), hanging);
            } else {
                set(level, at(m, sx, sz, d, side, s.i(), c, fy + 4), hanging);
            }
        }
        // light where the stairway opens into the cave
        Slice last = slices.get(slices.size() - 1);
        int lc = (last.wFrom() + last.wTo()) / 2;
        if (level.getBlockState(at(m, sx, sz, d, side, last.i(), lc, last.fy() + 5)).isSolid()) {
            set(level, at(m, sx, sz, d, side, last.i(), lc, last.fy() + 4), hanging);
        }

        // a fence along both sides of the cut, so nobody walks off the edge into it
        for (int i = 2; i < portal; i++) {
            for (int w : new int[] {-2, 2}) {
                at(m, sx, sz, d, side, i, w, 0);
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE || surf < gy - 1 || surf > gy + 1) continue;
                at(m, sx, sz, d, side, i, w, surf + 1);
                if (level.getBlockState(m).canBeReplaced()) set(level, m, fence);
            }
        }
        // nothing hollow under the forecourt
        for (int i = -3; i <= -1; i++) {
            for (int w = -1; w <= 1; w++) {
                for (int y = gy - 2; y >= gy - 5; y--) {
                    at(m, sx, sz, d, side, i, w, y);
                    if (!canTouch.test(m)) break;
                    BlockState st = level.getBlockState(m);
                    if (st.isSolid() && !st.is(Blocks.POWDER_SNOW)) break;
                    if (!st.getFluidState().isEmpty()) break;
                    set(level, m, Blocks.DIRT.defaultBlockState());
                }
            }
        }
        // walking up to the mouth: ground in front of it that is lower gets an earth forecourt level with the path
        // (a 2026-12-18 play test stood 2 blocks below the path, at the foot of a ledge, on a slope)
        for (int i = -2; i >= -4; i--) {
            // a flat forecourt level with the path (rows -2 and -3, where you stand to walk in), then a step down
            int want = i >= -3 ? gy : gy - 1;
            for (int w = -1; w <= 1; w++) {
                at(m, sx, sz, d, side, i, w, 0);
                if (!canTouch.test(m)) continue;
                int surf = surface(level, hm, m, canTouch);
                if (surf == Integer.MIN_VALUE || surf >= want || surf < want - 4) continue;
                for (int y = surf + 1; y <= want; y++) {
                    at(m, sx, sz, d, side, i, w, y);
                    if (!level.getBlockState(m).canBeReplaced() || !level.getFluidState(m).isEmpty()) break;
                    set(level, m, y == want ? Blocks.DIRT_PATH.defaultBlockState() : Blocks.DIRT.defaultBlockState());
                }
            }
        }
        // two lamp posts either side of the way in
        for (int w : new int[] {-2, 2}) {
            at(m, sx, sz, d, side, -2, w, 0);
            int surf = surface(level, hm, m, canTouch);
            if (surf == Integer.MIN_VALUE || Math.abs(surf - gy) > 1) continue;
            BlockPos base = at(m, sx, sz, d, side, -2, w, surf + 1).immutable();
            if (!level.getBlockState(base).canBeReplaced() || !level.getBlockState(base.above()).canBeReplaced()
                    || !level.getBlockState(base.above(2)).canBeReplaced()) continue;
            set(level, base, fence);
            set(level, base.above(), fence);
            set(level, base.above(2), Blocks.LANTERN.defaultBlockState());
        }
    }
}
