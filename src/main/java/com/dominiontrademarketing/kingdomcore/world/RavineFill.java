package com.dominiontrademarketing.kingdomcore.world;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Fills the ravines and surface holes of land that was made while carvers were still on (before 2026-12-18).
 * <p>
 * Ravines and carver caves are cut out of the ground after the terrain noise, so the noise still knows where the
 * ground was: the world generator's base height (no chunk is made for it). A column whose real ground is 3+ blocks
 * under that height and open to the sky is a carved hole; it is filled back up to the old ground with the same top
 * block as the ground around it, a few blocks of the soil under that, then stone. Lakes, rivers and the sea are not
 * holes (the base height ignores water). Nothing is filled in protected zones (town, spawn, boss gates), on kingdom
 * land, at wild sites, or where anything a player could have placed is in the hole (torches, planks, stairs, chests,
 * any block with block data...), and not while a player is down in it.
 * <p>
 * Each overworld chunk is checked once, the first time it loads after this update (saved on the chunk as
 * {@link WorldGen#RAVINE_PASS}). The noise work runs on one background thread; the main thread only reads and fills
 * blocks, a few milliseconds a tick at most. Chunks made after carvers were turned off are marked done when made.
 * Old land that is checked also gets the marked cave entrances new land gets ({@link CaveEntrances}).
 */
public final class RavineFill {
    /**
     * Bump to check every chunk again (for example after changing what counts as a hole). Chunks marked by
     * {@link #leaveAlone} are checked again too: a road in a cut is kept by its path blocks, its slopes are not.
     */
    public static final int VERSION = 1;
    /** Milliseconds of main thread time per tick, at most. */
    private static final long BUDGET_NS = 3_000_000L;
    private static final int MAX_IN_FLIGHT = 12;

    private static final Queue<Long> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> QUEUED = ConcurrentHashMap.newKeySet();
    private static final Queue<Plan> DONE = new ConcurrentLinkedQueue<>();
    private static final Map<Long, Long> NOT_BEFORE = new HashMap<>();
    private static final AtomicInteger IN_FLIGHT = new AtomicInteger();
    @Nullable
    private static ExecutorService worker;

    // numbers for /kingdom admin ravines
    private static final AtomicLong CHECKED = new AtomicLong(), NEW_CHUNKS = new AtomicLong(), HOLES = new AtomicLong(),
            COLUMNS = new AtomicLong(), BLOCKS = new AtomicLong(), SKIPPED_BUILT = new AtomicLong(),
            SKIPPED_PROTECTED = new AtomicLong(), MISMATCH = new AtomicLong(), ENTRANCES = new AtomicLong();

    private RavineFill() {}

    public static void register(IEventBus bus) {
        bus.addListener(RavineFill::onLoad);
        bus.addListener(RavineFill::onTick);
        bus.addListener((ServerStoppingEvent e) -> {
            if (worker != null) worker.shutdownNow();
            worker = null;
            QUEUE.clear();
            QUEUED.clear();
            DONE.clear();
            NOT_BEFORE.clear();
            IN_FLIGHT.set(0);
        });
    }

    private static void onLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (chunk.getData(WorldGen.RAVINE_PASS.get()) >= VERSION) return;
        if (event.isNewChunk()) {
            // made with carvers off: nothing to fill, and its cave entrances came from world generation
            mark(chunk);
            NEW_CHUNKS.incrementAndGet();
            return;
        }
        long key = chunk.getPos().toLong();
        if (QUEUED.add(key)) QUEUE.add(key);
    }

    private static void mark(LevelChunk chunk) {
        chunk.setData(WorldGen.RAVINE_PASS.get(), VERSION);
        chunk.setUnsaved(true);
    }

    // ------------------------------------------------------------------ the three stages

    /** What the main thread reads from a chunk: each column's real ground, and water standing on it. */
    record Snapshot(ChunkPos pos, int[] real, int[] liquidTop, boolean[] water) {}

    /** What the background thread works out: the holes to fill, each a list of columns with the height to fill to. */
    record Plan(ChunkPos pos, List<int[][]> holes, boolean mismatch) {}

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!CaveEntrances.UNSAVED.isEmpty()) EntranceBook.tick(server);
        ServerLevel level = server.overworld();
        long t0 = System.nanoTime();
        Zones zones = null;
        Plan plan;
        while (System.nanoTime() - t0 < BUDGET_NS && (plan = DONE.poll()) != null) {
            IN_FLIGHT.decrementAndGet();
            if (zones == null) zones = new Zones(server);
            apply(level, plan, zones, false);
        }
        if (QUEUE.isEmpty() || IN_FLIGHT.get() >= MAX_IN_FLIGHT) return;
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "kingdom_core ravine fill");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        long now = level.getGameTime();
        int tries = QUEUE.size();
        Long key;
        while (tries-- > 0 && IN_FLIGHT.get() < MAX_IN_FLIGHT && System.nanoTime() - t0 < BUDGET_NS && (key = QUEUE.poll()) != null) {
            Long wait = NOT_BEFORE.get(key);
            if (wait != null && now < wait) {
                QUEUE.add(key);
                continue;
            }
            NOT_BEFORE.remove(key);
            QUEUED.remove(key);
            ChunkPos cp = new ChunkPos(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
            if (chunk == null || chunk.getData(WorldGen.RAVINE_PASS.get()) >= VERSION) continue; // checked when it loads again
            if (builtSite(level, chunk)) {
                mark(chunk);
                continue;
            }
            Snapshot snap = snapshot(chunk);
            IN_FLIGHT.incrementAndGet();
            worker.submit(() -> {
                Plan p;
                try {
                    p = plan(level, snap);
                } catch (Throwable ex) {
                    KingdomCore.LOGGER.warn("Ravine fill: couldn't check chunk {}", snap.pos(), ex);
                    p = new Plan(snap.pos(), List.of(), true);
                }
                DONE.add(p);
            });
        }
    }

    /** A wild site (or another of our structures) touches this chunk: leave it as it was built. */
    private static boolean builtSite(ServerLevel level, LevelChunk chunk) {
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Structure s : chunk.getAllReferences().keySet()) {
            ResourceLocation id = reg.getKey(s);
            if (id != null && id.getNamespace().equals(KingdomCore.MODID)) return true;
        }
        return false;
    }

    private static boolean mineshaft(ServerLevel level, LevelChunk chunk) {
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Structure s : chunk.getAllReferences().keySet()) {
            ResourceLocation id = reg.getKey(s);
            if (id != null && id.getPath().contains("mineshaft")) return true;
        }
        return false;
    }

    /** Main thread: the real ground of every column (skipping trees and plants; water and lava count as hole). */
    static Snapshot snapshot(LevelChunk chunk) {
        int[] real = new int[256], liquidTop = new int[256];
        boolean[] water = new boolean[256];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int minY = chunk.getMinBuildHeight();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int i = lx * 16 + lz, x = chunk.getPos().getMinBlockX() + lx, z = chunk.getPos().getMinBlockZ() + lz;
                int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                real[i] = minY;
                liquidTop[i] = Integer.MIN_VALUE;
                for (int y = top; y > Math.max(minY, top - 140); y--) {
                    BlockState st = chunk.getBlockState(m.set(x, y, z));
                    if (!st.getFluidState().isEmpty()) {
                        if (liquidTop[i] == Integer.MIN_VALUE) {
                            liquidTop[i] = y;
                            water[i] = st.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                        }
                    }
                    if (st.blocksMotion() && !st.is(BlockTags.LEAVES) && !st.is(BlockTags.LOGS)) {
                        real[i] = y;
                        break;
                    }
                }
            }
        }
        return new Snapshot(chunk.getPos(), real, liquidTop, water);
    }

    /** Background thread: which columns are carved holes. Only reads the world generator, never the world. */
    static Plan plan(ServerLevel level, Snapshot s) {
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        int sea = gen.getSeaLevel();
        int[] real = s.real();
        int[] base = new int[256];
        Arrays.fill(base, Integer.MIN_VALUE);
        int x0 = s.pos().getMinBlockX(), z0 = s.pos().getMinBlockZ();
        java.util.function.IntUnaryOperator baseAt = i -> {
            if (base[i] == Integer.MIN_VALUE) {
                base[i] = gen.getBaseHeight(x0 + i / 16, z0 + i % 16, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1;
            }
            return base[i];
        };
        // cheap first look: columns well below the highest ground near them (inside the chunk)
        boolean[] candidate = new boolean[256];
        for (int i = 0; i < 256; i++) {
            int lx = i / 16, lz = i % 16, max = real[i];
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    int x = lx + dx, z = lz + dz;
                    if (x >= 0 && x < 16 && z >= 0 && z < 16) max = Math.max(max, real[x * 16 + z]);
                }
            }
            candidate[i] = real[i] < max - 3;
        }
        // safety: where the ground isn't a hole, the generator must agree with the real ground. If it doesn't
        // (terrain settings changed since this land was made), fill nothing here.
        int controls = 0, off = 0;
        for (int i : new int[] {2 * 16 + 2, 2 * 16 + 13, 13 * 16 + 2, 13 * 16 + 13, 7 * 16 + 7, 7 * 16 + 2, 2 * 16 + 7, 13 * 16 + 8}) {
            if (candidate[i]) continue;
            controls++;
            if (Math.abs(baseAt.applyAsInt(i) - real[i]) > 3) off++;
        }
        if (controls >= 3 && off * 2 > controls) return new Plan(s.pos(), List.of(), true);

        boolean[] sunk = new boolean[256], seen = new boolean[256];
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        for (int i = 0; i < 256; i++) {
            if (candidate[i]) {
                seen[i] = true;
                todo.add(i);
            }
        }
        while (!todo.isEmpty()) {
            int i = todo.poll();
            int b = baseAt.applyAsInt(i);
            // a pond full to the brim isn't a hole; a dry cut or one with water far down is
            boolean pond = s.water()[i] && s.liquidTop()[i] >= b - 2;
            if (b < sea || b - real[i] < 3 || pond) continue;
            sunk[i] = true;
            int lx = i / 16, lz = i % 16;
            int[][] near = {{lx + 1, lz}, {lx - 1, lz}, {lx, lz + 1}, {lx, lz - 1}};
            for (int[] n : near) {
                if (n[0] < 0 || n[0] > 15 || n[1] < 0 || n[1] > 15) continue;
                int j = n[0] * 16 + n[1];
                if (!seen[j]) {
                    seen[j] = true;
                    todo.add(j);
                }
            }
        }
        // join sunk columns into holes; tiny shallow dips are left alone
        List<int[][]> holes = new ArrayList<>();
        boolean[] used = new boolean[256];
        for (int i = 0; i < 256; i++) {
            if (!sunk[i] || used[i]) continue;
            List<int[]> cols = new ArrayList<>();
            ArrayDeque<Integer> q = new ArrayDeque<>();
            q.add(i);
            used[i] = true;
            int deepest = 0;
            boolean edge = false;
            while (!q.isEmpty()) {
                int c = q.poll();
                int lx = c / 16, lz = c % 16;
                cols.add(new int[] {x0 + lx, z0 + lz, real[c], base[c]});
                deepest = Math.max(deepest, base[c] - real[c]);
                if (lx == 0 || lx == 15 || lz == 0 || lz == 15) edge = true;
                int[][] near = {{lx + 1, lz}, {lx - 1, lz}, {lx, lz + 1}, {lx, lz - 1}};
                for (int[] n : near) {
                    if (n[0] < 0 || n[0] > 15 || n[1] < 0 || n[1] > 15) continue;
                    int j = n[0] * 16 + n[1];
                    if (sunk[j] && !used[j]) {
                        used[j] = true;
                        q.add(j);
                    }
                }
            }
            // a hole cut by the chunk edge carries on next door, so a small piece of one still counts
            if (deepest >= 4 && (cols.size() >= 4 || edge)) holes.add(cols.toArray(new int[0][]));
        }
        return new Plan(s.pos(), holes, false);
    }

    /** Protected zones and kingdom land, worked out once per tick. */
    static final class Zones {
        final List<Area> areas = new ArrayList<>();

        Zones(MinecraftServer server) {
            areas.addAll(Land.protectedZones(server).values());
            for (Clan c : KingdomData.get(server).clans().values()) {
                // the walls too, and a strip outside them: no hole is filled and no cave entrance dug against a kingdom
                Area t = c.walledLand();
                if (t != null) areas.add(t.grow(16));
            }
        }

        boolean protectedAt(int x, int z) {
            for (Area a : areas) if (a.contains(Area.OVERWORLD, x, z)) return true;
            return false;
        }
    }

    /** Main thread: fills the planned holes (checking again for players and their blocks), marks the chunk done. */
    static int apply(ServerLevel level, Plan plan, Zones zones, boolean ignorePlayers) {
        return apply(level, plan, zones, ignorePlayers, true);
    }

    /** {@code entrances}: also roll for a marked cave entrance in the chunk (off for the self test's fake ravine). */
    static int apply(ServerLevel level, Plan plan, Zones zones, boolean ignorePlayers, boolean entrances) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(plan.pos().x, plan.pos().z);
        if (chunk == null || chunk.getData(WorldGen.RAVINE_PASS.get()) >= VERSION) return 0; // checked when it loads again
        CHECKED.incrementAndGet();
        if (plan.mismatch()) {
            MISMATCH.incrementAndGet();
            mark(chunk);
            return 0;
        }
        if (!ignorePlayers) {
            // someone standing down in a hole here: try again in 30 seconds
            for (ServerPlayer p : level.players()) {
                if (p.chunkPosition().getChessboardDistance(plan.pos()) <= 1 && !plan.holes().isEmpty()) {
                    long key = plan.pos().toLong();
                    NOT_BEFORE.put(key, level.getGameTime() + 600);
                    CHECKED.decrementAndGet();
                    if (QUEUED.add(key)) QUEUE.add(key);
                    return 0;
                }
            }
        }
        boolean shaft = mineshaft(level, chunk);
        int filled = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int[][] hole : plan.holes()) {
            if (fillHole(level, chunk, hole, zones, shaft, m)) {
                filled++;
                HOLES.incrementAndGet();
            }
        }
        mark(chunk);
        // old land gets the same marked cave entrances as new land
        long seed = level.getSeed() ^ (plan.pos().toLong() * 0x9E3779B97F4A7C15L);
        RandomSource rnd = RandomSource.create(seed);
        if (entrances && rnd.nextInt(CaveEntrances.CHANCE) == 0) {
            var e = placeEntrance(level, plan.pos(), rnd, zones);
            if (e != null) ENTRANCES.incrementAndGet();
        }
        return filled;
    }

    /** Builds a cave entrance in a loaded chunk of finished land, only touching loaded, unprotected chunks. */
    @Nullable
    static CaveEntrances.Entrance placeEntrance(ServerLevel level, ChunkPos cp, RandomSource rnd, Zones zones) {
        return placeEntrance(level, cp, rnd, zones, false);
    }

    /** {@code anyDistance}: even close to another entrance (the admin command). */
    @Nullable
    static CaveEntrances.Entrance placeEntrance(ServerLevel level, ChunkPos cp, RandomSource rnd, Zones zones, boolean anyDistance) {
        Predicate<BlockPos> canTouch = p -> {
            int cx = p.getX() >> 4, cz = p.getZ() >> 4;
            return Math.abs(cx - cp.x) <= 1 && Math.abs(cz - cp.z) <= 1 && level.getChunkSource().getChunkNow(cx, cz) != null
                    && !zones.protectedAt(p.getX(), p.getZ());
        };
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                LevelChunk c = level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz);
                if (c == null || builtSite(level, c)) return null;
            }
        }
        CaveEntrances.Entrance e = CaveEntrances.place(level, cp, rnd, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, canTouch, anyDistance);
        if (e != null) {
            CaveEntrances.PLACED.add(e);
            CaveEntrances.UNSAVED.add(e);
        }
        return e;
    }

    /**
     * Land a builder of ours has shaped on purpose (a road cut through a hill, the slope around the town, a levelled
     * yard): its chunks count as checked, so the cut is never taken for a ravine and filled back in. Play test
     * 2026-12-18: the town's south road ran into a wall of grass where it cut through a rise.
     */
    public static void leaveAlone(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                if (chunk.getData(WorldGen.RAVINE_PASS.get()) < VERSION) mark(chunk);
            }
        }
    }

    /**
     * The columns (x, z, real ground, height it would be filled to) of the holes a check of this chunk would fill
     * right now, whether or not the chunk was checked before. Changes nothing (boot check: no road is among them).
     */
    public static List<int[]> wouldFill(ServerLevel level, LevelChunk chunk) {
        List<int[]> out = new ArrayList<>();
        if (builtSite(level, chunk)) return out;
        Plan p = plan(level, snapshot(chunk));
        if (p.mismatch()) return out;
        Zones zones = new Zones(level.getServer());
        boolean shaft = mineshaft(level, chunk);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int[][] hole : p.holes()) if (leftAlone(chunk, hole, zones, shaft, m) == 0) out.addAll(Arrays.asList(hole));
        return out;
    }

    /** Why a hole isn't filled: 1 = protected land, 2 = something built in it, 0 = nothing, it is filled. */
    private static int leftAlone(LevelChunk chunk, int[][] hole, Zones zones, boolean mineshaft, BlockPos.MutableBlockPos m) {
        for (int[] c : hole) if (zones.protectedAt(c[0], c[1])) return 1;
        // anything a player could have put there (or a dungeon, or a road of ours): leave the whole hole alone
        for (int[] c : hole) {
            for (int y = c[2] - 1; y <= c[3] + 2; y++) {
                if (playerMade(chunk.getBlockState(m.set(c[0], y, c[1])), mineshaft)) return 2;
            }
        }
        return 0;
    }

    private static boolean fillHole(ServerLevel level, LevelChunk chunk, int[][] hole, Zones zones, boolean mineshaft, BlockPos.MutableBlockPos m) {
        int why = leftAlone(chunk, hole, zones, mineshaft, m);
        if (why != 0) {
            (why == 1 ? SKIPPED_PROTECTED : SKIPPED_BUILT).incrementAndGet();
            return false;
        }
        // the ground around the hole: its top block and the soil under it
        Map<BlockState, Integer> tops = new HashMap<>(), subs = new HashMap<>();
        Set<Long> inHole = new java.util.HashSet<>();
        for (int[] c : hole) inHole.add(BlockPos.asLong(c[0], 0, c[1]));
        for (int[] c : hole) {
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + d[0], z = c[1] + d[1];
                if (inHole.contains(BlockPos.asLong(x, 0, z))) continue;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                if (Math.abs(top - c[3]) > 2) continue;
                BlockState t = level.getBlockState(m.set(x, top, z));
                if (natural(t)) tops.merge(t, 1, Integer::sum);
                BlockState u = level.getBlockState(m.set(x, top - 2, z));
                if (natural(u)) subs.merge(u, 1, Integer::sum);
            }
        }
        BlockState top = most(tops, Blocks.GRASS_BLOCK.defaultBlockState());
        BlockState sub = most(subs, top.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : top);
        if (sub.is(Blocks.GRASS_BLOCK)) sub = Blocks.DIRT.defaultBlockState();
        if (sub.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) {
            sub = sub.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        int placed = 0;
        for (int[] c : hole) {
            for (int y = c[2] + 1; y <= c[3]; y++) {
                m.set(c[0], y, c[1]);
                BlockState st = chunk.getBlockState(m);
                if (!fillable(st)) continue;
                int depth = c[3] - y;
                BlockState put = depth == 0 ? top : depth <= 3 ? sub : y < 0 ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState();
                level.setBlock(m, put, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                placed++;
            }
            // snow, flowers or grass that sat on the old hole floor and is now buried are gone; plants above stay
            COLUMNS.incrementAndGet();
        }
        BLOCKS.addAndGet(placed);
        return true;
    }

    private static BlockState most(Map<BlockState, Integer> counts, BlockState fallback) {
        BlockState best = fallback;
        int n = 0;
        for (var e : counts.entrySet()) {
            if (e.getValue() > n) {
                n = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    /** Ground a hole can be filled with: plain natural blocks, nothing with block data. */
    private static boolean natural(BlockState st) {
        return st.blocksMotion() && !st.hasBlockEntity() && !playerMade(st, false) && !st.is(BlockTags.LEAVES) && !st.is(BlockTags.LOGS)
                && st.getFluidState().isEmpty() && !st.is(Blocks.BEDROCK);
    }

    /** What filling replaces: air, water, lava, plants, snow, vines, leaves and trees that grew in the hole. */
    private static boolean fillable(BlockState st) {
        return st.isAir() || !st.getFluidState().isEmpty() || st.canBeReplaced() || st.is(BlockTags.LEAVES) || st.is(BlockTags.LOGS)
                || st.is(Blocks.POINTED_DRIPSTONE) || st.is(Blocks.MOSS_CARPET) || st.is(Blocks.COBWEB) || st.is(BlockTags.FLOWERS)
                || st.is(BlockTags.SAPLINGS) || st.is(Blocks.SNOW) || st.is(Blocks.MAGMA_BLOCK);
    }

    /**
     * A block a player (or a dungeon) could have put there, as opposed to natural ground and plants. Mineshaft wood is
     * allowed in chunks a mineshaft runs through.
     */
    public static boolean playerMade(BlockState st, boolean mineshaft) {
        if (st.hasBlockEntity()) return true;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(st.getBlock());
        if (id.getNamespace().equals(KingdomCore.MODID)) return true;
        if (!mineshaft && (st.is(BlockTags.PLANKS) || st.is(BlockTags.WOODEN_FENCES) || st.is(BlockTags.RAILS))) return true;
        Block b = st.getBlock();
        return st.is(BlockTags.WOOL) || st.is(BlockTags.BEDS) || st.is(BlockTags.DOORS) || st.is(BlockTags.TRAPDOORS) || st.is(BlockTags.ALL_SIGNS)
                || st.is(BlockTags.SLABS) || st.is(BlockTags.STAIRS) || st.is(BlockTags.WALLS) || st.is(BlockTags.FENCE_GATES)
                || st.is(BlockTags.BUTTONS) || st.is(BlockTags.PRESSURE_PLATES) || st.is(BlockTags.CANDLES) || st.is(BlockTags.IMPERMEABLE)
                || st.is(BlockTags.STONE_BRICKS) || st.is(BlockTags.WOOL_CARPETS) || st.is(Blocks.COBBLESTONE) || st.is(Blocks.BRICKS)
                || st.is(Blocks.SCAFFOLDING) || st.is(Blocks.DIRT_PATH) || st.is(Blocks.CRAFTING_TABLE) || st.is(Blocks.HAY_BLOCK) || st.is(Blocks.TORCH)
                || b instanceof BaseTorchBlock || b instanceof LanternBlock || b instanceof LadderBlock;
    }

    // ------------------------------------------------------------------ admin and tests

    /** /kingdom admin ravines */
    public static Component status() {
        return Component.literal("Ravine fill (old land, checked once per chunk as it loads): " + CHECKED.get() + " chunks checked, "
                + NEW_CHUNKS.get() + " new chunks (carvers off, nothing to fill), " + HOLES.get() + " holes filled (" + COLUMNS.get()
                + " columns, " + BLOCKS.get() + " blocks), left alone: " + SKIPPED_BUILT.get() + " with player blocks, "
                + SKIPPED_PROTECTED.get() + " on protected or kingdom land, " + MISMATCH.get() + " chunks where the terrain didn't match. "
                + ENTRANCES.get() + " cave entrances added to old land; " + CaveEntrances.PLACED.size() + " entrances built since start. "
                + QUEUE.size() + " chunks waiting. Entrance " + CaveEntrances.failures() + ". " + OldLandOres.status() + " Old-style entrances lined: " + EntranceRestyle.RESTYLED.get() + ", closed up (too close to another or on kingdom land): " + EntranceRestyle.REMOVED.get() + "." + " " + CaveLight.status());
    }

    /**
     * /kingdom admin caves find: the nearest entrance built since the server started, as
     * "CAVE_ENTRANCE x y z dx dz steps" (x y z = where to stand outside, dx dz = the way in). With none near, builds one
     * in a loaded chunk around {@code near}.
     */
    public static Component findEntrance(ServerLevel level, BlockPos near) {
        CaveEntrances.Entrance best = null;
        double bestD = 1200 * 1200;
        for (CaveEntrances.Entrance e : CaveEntrances.placed()) {
            // one on a clan's land may lie under its walls, roads or buildings by now
            if (onKingdomLand(level, e.outside())) continue;
            double d = e.outside().distSqr(near);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        if (best == null) {
            Zones zones = new Zones(level.getServer());
            ChunkPos c = new ChunkPos(near);
            outer:
            for (int r = 1; r <= 6; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        ChunkPos cp = new ChunkPos(c.x + dx, c.z + dz);
                        if (onKingdomLand(level, cp.getMiddleBlockPosition(64))) continue;
                        // finished land: load the chunks around it first
                        for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) level.getChunk(cp.x + ax, cp.z + az);
                        best = placeEntrance(level, cp, RandomSource.create(cp.toLong()), zones, true);
                        if (best != null) break outer;
                    }
                }
            }
        }
        if (best == null) return Component.literal("No cave entrance near " + near.getX() + " " + near.getZ() + " (no cave close below).");
        // every entrance built this session whose land is loaded is checked too, so a bad one anywhere shows up in
        // the play test, not just the nearest (968 179 9 on a snowy peak failed runs depending on which was nearest)
        StringBuilder broken = new StringBuilder();
        int checked = 0;
        for (CaveEntrances.Entrance e : CaveEntrances.placed()) {
            if (!level.hasChunkAt(e.outside()) || !level.hasChunkAt(e.outside().relative(e.dir(), e.steps() + 4))) continue;
            if (townBuiltOver(level, e)) continue;
            checked++;
            String walk = walkable(level, e);
            if (walk != null) broken.append(" CAVE_ENTRANCE_BROKEN [").append(e).append("]: ").append(walk).append(';');
        }
        return Component.literal("CAVE_ENTRANCE " + best + " / " + checked + " entrances checked" + broken);
    }

    /** True on a clan's land or within 16 blocks of its wall band. */
    static boolean onKingdomLand(ServerLevel level, BlockPos p) {
        String dim = level.dimension().location().toString();
        for (com.dominiontrademarketing.kingdomcore.data.Clan clan : com.dominiontrademarketing.kingdomcore.data.KingdomData.get(level.getServer()).clans().values()) {
            com.dominiontrademarketing.kingdomcore.rules.Area land = clan.walledLand();
            if (land != null && land.grow(16).contains(dim, p.getX(), p.getZ())) return true;
        }
        return false;
    }

    /** Checks one loaded chunk right now (self test): snapshot, plan and fill on this thread. Returns holes filled. */
    public static int checkNow(ServerLevel level, LevelChunk chunk) {
        chunk.setData(WorldGen.RAVINE_PASS.get(), 0);
        Plan p = plan(level, snapshot(chunk));
        // no cave entrance here: one built over the fake ravine would read as ground filled too high
        return apply(level, p, new Zones(level.getServer()), true, false);
    }

    /** Self test: carves a fake ravine into finished ground, checks it is filled back; with a torch in it, it isn't. */
    public static String selfTest(ServerLevel level, BlockPos center) {
        List<String> bad = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        var carver = level.registryAccess().registryOrThrow(Registries.CONFIGURED_CARVER)
                .get(ResourceLocation.withDefaultNamespace("canyon"));
        if (carver == null) bad.add("no minecraft:canyon carver");
        else if (carver.config().probability > 0) bad.add("canyon carver still on (probability " + carver.config().probability + ")");
        if (!level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).containsKey(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "cave_entrance"))) {
            bad.add("no kingdom_core:cave_entrance placed feature");
        }
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        int tested = 0;
        for (int t = 0; t < 24 && tested < 1; t++) {
            ChunkPos cp = new ChunkPos((center.getX() >> 4) + 20 + t * 3, (center.getZ() >> 4) - 20);
            LevelChunk chunk = level.getChunk(cp.x, cp.z);
            for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) level.getChunk(cp.x + ax, cp.z + az);
            if (builtSite(level, chunk)) continue;
            // a 3 x 10 strip of land where the real ground matches the generator: carve 12 deep
            int x0 = cp.getMinBlockX() + 5, z0 = cp.getMinBlockZ() + 3;
            List<int[]> cols = new ArrayList<>();
            boolean ok = true;
            Snapshot s = snapshot(chunk);
            for (int dx = 0; dx < 3 && ok; dx++) {
                for (int dz = 0; dz < 10 && ok; dz++) {
                    int x = x0 + dx, z = z0 + dz;
                    int i = (x - cp.getMinBlockX()) * 16 + (z - cp.getMinBlockZ());
                    int base = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1;
                    if (base < gen.getSeaLevel() + 2 || base != s.real()[i] || s.liquidTop()[i] != Integer.MIN_VALUE) ok = false;
                    cols.add(new int[] {x, z, base});
                }
            }
            if (!ok) continue;
            tested++;
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            BlockState topWas = level.getBlockState(m.set(cols.get(0)[0], cols.get(0)[2], cols.get(0)[1]));
            Runnable carve = () -> {
                for (int[] c : cols) for (int y = c[2] - 11; y <= c[2] + 3; y++) level.setBlock(m.set(c[0], y, c[1]), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            };
            carve.run();
            int filled = checkNow(level, chunk);
            if (filled < 1) bad.add("a carved 3x10 ravine 12 deep at " + x0 + " " + z0 + " wasn't filled");
            for (int[] c : cols) {
                int real = snapshot(chunk).real()[(c[0] - cp.getMinBlockX()) * 16 + (c[1] - cp.getMinBlockZ())];
                if (real != c[2]) {
                    bad.add("column " + c[0] + " " + c[1] + " filled to " + real + ", ground was " + c[2]);
                    break;
                }
            }
            BlockState topNow = level.getBlockState(m.set(cols.get(4)[0], cols.get(4)[2], cols.get(4)[1]));
            if (topNow.getBlock() != topWas.getBlock()) notes.add("top " + topNow.getBlock() + " (was " + topWas.getBlock() + ")");
            // someone's torch down in it: left alone
            carve.run();
            level.setBlock(m.set(cols.get(5)[0], cols.get(5)[2] - 11, cols.get(5)[1]), Blocks.TORCH.defaultBlockState(), Block.UPDATE_CLIENTS);
            if (checkNow(level, chunk) != 0) bad.add("a ravine with a torch in it was filled");
            // put it back for the rest of the tests
            for (int[] c : cols) {
                for (int y = c[2] - 11; y <= c[2]; y++) level.setBlock(m.set(c[0], y, c[1]), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            notes.add("ravine at " + x0 + " " + z0 + " filled");
        }
        if (tested == 0) bad.add("no flat dry land to test a ravine on");
        // cave entrances on finished land: some chunks have a cave close enough below
        Zones zones = new Zones(level.getServer());
        int tries = 0, built = 0;
        CaveEntrances.Entrance first = null;
        for (int t = 0; t < 24 && built < 3; t++) {
            // spread out: no entrance is built within CaveEntrances.GAP_BETWEEN blocks of another
            ChunkPos cp = new ChunkPos((center.getX() >> 4) - 30 + (t % 6) * 8, (center.getZ() >> 4) + 25 + (t / 6) * 8);
            for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) level.getChunk(cp.x + ax, cp.z + az);
            tries++;
            var e = placeEntrance(level, cp, RandomSource.create(cp.toLong()), zones);
            if (e != null) {
                built++;
                if (first == null) first = e;
            }
        }
        if (built == 0) bad.add("no cave entrance could be built in " + tries + " chunks");
        else {
            // every entrance built so far whose land is loaded, world generation's too (snowy peaks, slopes)
            int walked = 0, underTown = 0;
            for (CaveEntrances.Entrance e : CaveEntrances.placed()) {
                if (!level.hasChunkAt(e.outside()) || !level.hasChunkAt(e.outside().relative(e.dir(), e.steps() + 4))) continue;
                if (townBuiltOver(level, e)) {
                    underTown++;
                    continue;
                }
                walked++;
                String walk = walkable(level, e);
                if (walk != null) bad.add("entrance " + e + ": " + walk);
                // and sitting in the land, not standing out of a hillside
                String bare = CaveEntrances.exposed(level, e);
                if (bare != null) bad.add("entrance " + e + " stands out of the land: " + bare);
                // and nothing to sink into where you stand
                for (int i = -1; i <= 1; i++) {
                    BlockPos p = e.outside().relative(e.dir(), i);
                    for (BlockPos q : new BlockPos[] {p.below(), p, p.above()}) {
                        if (level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)) bad.add("entrance " + e + ": powder snow at " + q.toShortString());
                    }
                }
            }
            notes.add(walked + " entrances walked" + (underTown > 0 ? " (" + underTown + " skipped: a town was placed over them later)" : ""));
            if (walked == 0) bad.add("no built entrance could be walked (all " + underTown + " are where a town was placed)");
        }
        notes.add("entrances built in " + built + " of " + tries + " chunks tried" + (first == null ? "" : ", first " + first.depth() + " deep"
                + (first.steps2() > 0 ? " (switchback)" : "")) + "; " + CaveEntrances.failures());
        return (bad.isEmpty() ? "OK" : "FAIL " + bad) + " " + String.join("; ", notes);
    }

    /** Null when you can walk from outside the entrance down its stairs (and the switchback) into open cave; else what's wrong. */
    /**
     * An entrance that a town was placed over after it was built (only the tests do that: they generate land, then put
     * a town on it, which levels the hills the entrances were in). No entrance is ever built this close to a town.
     */
    static boolean townBuiltOver(ServerLevel level, CaveEntrances.Entrance e) {
        BlockPos p = e.outside();
        if (new Zones(level.getServer()).protectedAt(p.getX(), p.getZ())) return true;
        BlockPos test = testTown;
        if (test != null && Math.hypot(p.getX() - test.getX(), p.getZ() - test.getZ()) < CaveEntrances.TOWN_GAP) return true;
        BlockPos town = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.center(level.getServer());
        return Math.hypot(p.getX() - town.getX(), p.getZ() - town.getZ()) < CaveEntrances.TOWN_GAP;
    }

    /** Boot check only: the middle of the town it placed on generated land (it registers no town zone there). */
    public static volatile BlockPos testTown;

    static String walkable(ServerLevel level, CaveEntrances.Entrance e) {
        BlockPos p = e.outside();
        int gy = p.getY() - 1;
        BlockPos start = p.relative(e.dir(), 2).below(); // step 0 on the ground
        List<BlockPos> floors = new ArrayList<>();
        // from where you stand outside (two rows before the stairs) on down: the forecourt is level with the path
        for (int i = -3; i <= e.steps(); i++) floors.add(start.relative(e.dir(), i).atY(gy - Math.max(i, 0)));
        if (e.steps2() > 0) {
            // the landing: half a step under the first flight, level with the second flight's first stair (no jump)
            for (int i = e.steps() + 1; i <= e.steps() + CaveEntrances.LANDING; i++) {
                for (int w : new int[] {0, CaveEntrances.GAP}) floors.add(start.relative(e.dir(), i).relative(e.turn(), w).atY(gy - e.steps() - 1));
            }
            for (int k = 1; k <= e.steps2(); k++) {
                floors.add(start.relative(e.dir(), e.steps() + 1 - k).relative(e.turn(), CaveEntrances.GAP).atY(gy - e.steps() - k));
            }
        }
        for (BlockPos floor : floors) {
            if (!level.getBlockState(floor).blocksMotion()) {
                return "no floor at " + floor.toShortString() + " (" + BuiltInRegistries.BLOCK.getKey(level.getBlockState(floor).getBlock()).getPath()
                        + " over " + BuiltInRegistries.BLOCK.getKey(level.getBlockState(floor.below()).getBlock()).getPath()
                        + ", under " + BuiltInRegistries.BLOCK.getKey(level.getBlockState(floor.above()).getBlock()).getPath() + ")";
            }
            // anything you can't walk through counts, not only full blocks: a fence, a wall, deep snow, a cobweb or powder
            // snow in the way stopped the play test at 968 179 9 (2026-12-18 21:16-22:40 UTC) while this check passed
            for (int h = 1; h <= 3; h++) {
                BlockPos q = floor.above(h);
                BlockState st = level.getBlockState(q);
                if (st.blocksMotion() || !st.getCollisionShape(level, q).isEmpty() || st.is(net.minecraft.world.level.block.Blocks.COBWEB)
                        || st.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW) || !st.getFluidState().isEmpty()) {
                    return "blocked at " + q.toShortString() + " by " + BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
                }
            }
        }
        return null;
    }

}
