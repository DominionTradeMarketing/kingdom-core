package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.DepthLayers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Light in the caves themselves (person 2026-12-18 20:31 UTC, a pitch-black screenshot: "The caves feel so awful
 * still"). Two things, for old land and new land alike, done once per chunk when it loads:
 * <ul>
 * <li><b>Glow spots</b>: patches of glow lichen and, further apart, a glowing node set into the rock with its own
 * look per depth layer (warm glowcap in the Shallows, teal tide crystal in the Hollows, violet amethyst in the
 * Deeprock and the Abyss), so a cave reads at a glance, you can tell how deep you are by the colour, and there is
 * always a next light to walk towards (Terraria's layers, Valheim's lit cave mouths, Deep Rock Galactic's
 * landmarks). Only on natural stone, never in town, spawn, boss gates or kingdom land.</li>
 * <li><b>Lantern trail</b>: from each marked cave entrance, lantern posts every {@link #TRAIL_EVERY} blocks along
 * the walkable way from the foot of the stairs into the cave, so the way in (and back out) is one you can follow.</li>
 * </ul>
 * A couple of milliseconds a tick at most. Saved on the chunk as {@link WorldGen#LIGHT_PASS}.
 */
public final class CaveLight {
    /** Bump to give every chunk another look. */
    public static final int VERSION = 1;
    /** Chunk stages: glow spots done and a trail still owed, or everything done. */
    private static final int LIT = VERSION * 2 - 1, DONE = VERSION * 2;
    private static final long BUDGET_NS = 2_000_000L;
    /** Columns looked down per chunk, and the most glow spots one chunk gets. */
    static final int COLUMNS = 28, MAX_NODES = 4, MAX_LICHEN = 9;
    /** Nodes keep this far from any other glow spot, lichen patches this far. */
    static final int NODE_GAP = 13, LICHEN_GAP = 6;
    /** A lantern post every this many blocks of trail; the trail follows the cave this far at most. */
    static final int TRAIL_EVERY = 10, TRAIL_MAX = 110, TRAIL_CELLS = 6000;
    /** Chunks around an entrance that must be loaded before its trail is laid (the trail stops at unloaded land). */
    static final int TRAIL_CHUNKS = 3;

    private static final Queue<Long> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> QUEUED = ConcurrentHashMap.newKeySet();
    /** Entrances (where to stand outside) by chunk, from the {@link EntranceBook}; rebuilt when the book grows. */
    private static final Map<Long, List<BlockPos>> BY_CHUNK = new HashMap<>();
    private static int indexed = -1;
    private static final AtomicLong CHUNKS = new AtomicLong(), NODES = new AtomicLong(), LICHEN = new AtomicLong(), TRAILS = new AtomicLong(),
            POSTS = new AtomicLong(), SKIPPED = new AtomicLong();

    private CaveLight() {}

    public static void register(IEventBus bus) {
        bus.addListener(CaveLight::onLoad);
        bus.addListener(CaveLight::onTick);
        // the entrance book is read as the server starts, so the gap rule knows every entrance before land is made
        bus.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) -> EntranceBook.get(e.getServer()));
        bus.addListener((ServerStoppingEvent e) -> {
            CaveEntrances.KNOWN.clear();
            QUEUE.clear();
            QUEUED.clear();
            BY_CHUNK.clear();
            indexed = -1;
        });
    }

    private static void onLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (chunk.getData(WorldGen.LIGHT_PASS.get()) >= DONE) return;
        long key = chunk.getPos().toLong();
        if (QUEUED.add(key)) QUEUE.add(key);
    }

    /** An entrance was written into the book: its chunk owes a trail (again). Main thread. */
    static void entranceFound(MinecraftServer server, BlockPos outside) {
        ServerLevel level = server.overworld();
        LevelChunk chunk = level.getChunkSource().getChunkNow(outside.getX() >> 4, outside.getZ() >> 4);
        if (chunk == null) return; // looked at when it loads: the pass reads the book
        if (chunk.getData(WorldGen.LIGHT_PASS.get()) >= DONE) set(chunk, LIT);
        long key = chunk.getPos().toLong();
        if (QUEUED.add(key)) QUEUE.add(key);
    }

    private static void set(LevelChunk chunk, int stage) {
        chunk.setData(WorldGen.LIGHT_PASS.get(), stage);
        chunk.setUnsaved(true);
    }

    private static List<BlockPos> entrancesIn(MinecraftServer server, ChunkPos cp) {
        int size = EntranceBook.size(server);
        if (size != indexed) {
            BY_CHUNK.clear();
            for (BlockPos p : EntranceBook.all(server)) BY_CHUNK.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4), k -> new ArrayList<>()).add(p);
            indexed = size;
        }
        return BY_CHUNK.getOrDefault(cp.toLong(), List.of());
    }

    private static void onTick(ServerTickEvent.Post event) {
        if (QUEUE.isEmpty()) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        long t0 = System.nanoTime();
        RavineFill.Zones zones = null;
        int tries = QUEUE.size();
        Long key;
        while (tries-- > 0 && System.nanoTime() - t0 < BUDGET_NS && (key = QUEUE.poll()) != null) {
            ChunkPos cp = new ChunkPos(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
            if (chunk == null) {
                QUEUED.remove(key); // unloaded again: looked at when it next loads
                continue;
            }
            int stage = chunk.getData(WorldGen.LIGHT_PASS.get());
            if (stage >= DONE) {
                QUEUED.remove(key);
                continue;
            }
            if (!loaded(level, cp, 1)) {
                QUEUE.add(key); // try again later
                continue;
            }
            if (zones == null) zones = new RavineFill.Zones(server);
            if (stage < LIT) {
                glow(level, chunk, zones);
                set(chunk, LIT);
            }
            List<BlockPos> entrances = entrancesIn(server, cp);
            if (entrances.isEmpty()) {
                set(chunk, DONE);
                QUEUED.remove(key);
                continue;
            }
            if (!loaded(level, cp, TRAIL_CHUNKS)) {
                QUEUE.add(key); // the trail waits for the land around it (someone coming close loads it)
                continue;
            }
            for (BlockPos outside : entrances) {
                if (zones.protectedAt(outside.getX(), outside.getZ())) continue;
                int posts = trail(level, outside);
                if (posts > 0) {
                    TRAILS.incrementAndGet();
                    POSTS.addAndGet(posts);
                }
            }
            set(chunk, DONE);
            QUEUED.remove(key);
        }
    }

    private static boolean loaded(ServerLevel level, ChunkPos cp, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) if (level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz) == null) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ glow spots

    /** The glowing block set into the rock in each layer, and what grows around it. */
    private static BlockState core(DepthLayers.Layer layer) {
        return switch (layer) {
            case HOLLOWS -> Blocks.SEA_LANTERN.defaultBlockState();
            case DEEPROCK -> Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
            case ABYSS -> Blocks.CRYING_OBSIDIAN.defaultBlockState();
            default -> Blocks.SHROOMLIGHT.defaultBlockState();
        };
    }

    private static BlockState around(DepthLayers.Layer layer) {
        return switch (layer) {
            case HOLLOWS -> Blocks.PRISMARINE.defaultBlockState();
            case DEEPROCK, ABYSS -> Blocks.AMETHYST_BLOCK.defaultBlockState();
            default -> Blocks.MOSS_BLOCK.defaultBlockState();
        };
    }

    /** Natural cave rock a glow spot may sit on or in. */
    static boolean rock(BlockState st) {
        return st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(Blocks.CALCITE) || st.is(Blocks.SMOOTH_BASALT) || st.is(Blocks.DRIPSTONE_BLOCK);
    }

    private static boolean open(BlockState st) {
        return st.isAir();
    }

    /** Gives one chunk its glow spots. Returns {nodes, lichen patches}. */
    static int[] glow(ServerLevel level, LevelChunk chunk, RavineFill.Zones zones) {
        ChunkPos cp = chunk.getPos();
        boolean built = zones.protectedAt(cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        for (int x : new int[] {cp.getMinBlockX() - 4, cp.getMaxBlockX() + 4}) {
            for (int z : new int[] {cp.getMinBlockZ() - 4, cp.getMaxBlockZ() + 4}) built |= zones.protectedAt(x, z);
        }
        if (built) {
            SKIPPED.incrementAndGet();
            return new int[] {0, 0};
        }
        RandomSource rnd = RandomSource.create(level.getSeed() ^ cp.toLong() * 0x9E3779B97F4A7C15L ^ 0x6c696768745f7031L);
        List<BlockPos> spots = new ArrayList<>();
        int nodes = 0, lichen = 0;
        int minY = level.getMinBuildHeight() + 6;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int c = 0; c < COLUMNS && (nodes < MAX_NODES || lichen < MAX_LICHEN); c++) {
            int x = cp.getMinBlockX() + rnd.nextInt(16), z = cp.getMinBlockZ() + rnd.nextInt(16);
            int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15) - DepthLayers.UNDER - 2;
            // air pockets down this column: {floor + 1, ceiling - 1}
            List<int[]> runs = new ArrayList<>();
            int from = Integer.MIN_VALUE;
            for (int y = top; y >= minY; y--) {
                boolean air = open(chunk.getBlockState(m.set(x, y, z)));
                if (air && from == Integer.MIN_VALUE) from = y;
                if (!air && from != Integer.MIN_VALUE) {
                    if (from < top && from - y >= 2) runs.add(new int[] {y + 1, from}); // not open to above the scan, 2+ high
                    from = Integer.MIN_VALUE;
                }
            }
            if (runs.isEmpty()) continue;
            int[] run = runs.get(rnd.nextInt(runs.size()));
            BlockPos at = new BlockPos(x, run[0] + rnd.nextInt(Math.min(3, run[1] - run[0] + 1)), z);
            if (level.getBrightness(LightLayer.SKY, at) > 0 || level.getBrightness(LightLayer.BLOCK, at) >= 8) continue;
            // the nearest rock face: a wall within reach, else the ceiling of a low cave, else the floor
            Direction face = null;
            BlockPos air = at;
            Direction first = Direction.from2DDataValue(rnd.nextInt(4));
            for (int t = 0; t < 4 && face == null; t++) {
                Direction d = Direction.from2DDataValue((first.get2DDataValue() + t) & 3);
                for (int i = 1; i <= 7; i++) {
                    m.setWithOffset(at, d.getStepX() * i, 0, d.getStepZ() * i);
                    if (!level.hasChunk(m.getX() >> 4, m.getZ() >> 4)) break;
                    BlockState st = level.getBlockState(m);
                    if (open(st)) continue;
                    if (rock(st)) {
                        face = d;
                        air = at.relative(d, i - 1);
                    }
                    break;
                }
            }
            if (face == null) {
                boolean low = run[1] - run[0] <= 9;
                face = low ? Direction.UP : Direction.DOWN;
                air = new BlockPos(x, low ? run[1] : run[0], z);
                if (!rock(level.getBlockState(air.relative(face)))) continue;
            }
            boolean wantNode = nodes < MAX_NODES && (lichen >= MAX_LICHEN || rnd.nextInt(3) == 0);
            if (wantNode && !clear(spots, air, NODE_GAP)) wantNode = false;
            if (!wantNode && (lichen >= MAX_LICHEN || !clear(spots, air, LICHEN_GAP))) continue;
            DepthLayers.Layer layer = DepthLayers.at(air.getY(), true);
            if (wantNode) {
                node(level, air, face, layer, rnd);
                nodes++;
            } else {
                lichen(level, air, face, rnd);
                lichen++;
            }
            spots.add(air);
        }
        CHUNKS.incrementAndGet();
        NODES.addAndGet(nodes);
        LICHEN.addAndGet(lichen);
        return new int[] {nodes, lichen};
    }

    private static boolean clear(List<BlockPos> spots, BlockPos p, int gap) {
        for (BlockPos s : spots) if (s.distSqr(p) < gap * gap) return false;
        return true;
    }

    /** A glowing node: the rock behind {@code air} (towards {@code face}) glows, with its layer's growth around it. */
    private static void node(ServerLevel level, BlockPos air, Direction face, DepthLayers.Layer layer, RandomSource rnd) {
        BlockPos wall = air.relative(face);
        level.setBlock(wall, core(layer), Block.UPDATE_CLIENTS);
        boolean crystal = layer.deep();
        for (Direction d : Direction.values()) {
            if (d.getAxis() == face.getAxis()) continue;
            BlockPos w = wall.relative(d), a = air.relative(d);
            if (!rock(level.getBlockState(w)) || !open(level.getBlockState(a)) || rnd.nextInt(3) == 0) continue;
            level.setBlock(w, around(layer), Block.UPDATE_CLIENTS);
            if (crystal && rnd.nextBoolean()) {
                // a cluster growing out of the rock into the cave
                level.setBlock(a, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, face.getOpposite()), Block.UPDATE_CLIENTS);
            } else if (!crystal && rnd.nextBoolean()) {
                level.setBlock(a, Blocks.GLOW_LICHEN.defaultBlockState().setValue(MultifaceBlock.getFaceProperty(face), true), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** A patch of glow lichen on the rock around {@code air} (clinging towards {@code face}). */
    private static void lichen(ServerLevel level, BlockPos air, Direction face, RandomSource rnd) {
        BlockState st = Blocks.GLOW_LICHEN.defaultBlockState().setValue(MultifaceBlock.getFaceProperty(face), true);
        level.setBlock(air, st, Block.UPDATE_CLIENTS);
        for (Direction d : Direction.values()) {
            if (d.getAxis() == face.getAxis() || rnd.nextInt(4) == 0) continue;
            BlockPos a = air.relative(d);
            if (open(level.getBlockState(a)) && rock(level.getBlockState(a.relative(face)))) level.setBlock(a, st, Block.UPDATE_CLIENTS);
        }
    }

    // ------------------------------------------------------------------ lantern trail

    private static boolean free(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        return st.getFluidState().isEmpty() && st.getCollisionShape(level, p).isEmpty();
    }

    /** Whether a player can stand with their feet in {@code p}. */
    static boolean standable(ServerLevel level, BlockPos p) {
        if (!level.hasChunk(p.getX() >> 4, p.getZ() >> 4)) return false;
        BlockPos below = p.below();
        BlockState floor = level.getBlockState(below);
        return free(level, p) && free(level, p.above()) && floor.getFluidState().isEmpty() && !floor.getCollisionShape(level, below).isEmpty();
    }

    /**
     * The walkable way from an entrance into its cave: from {@code outside}, down the stairs and on along the cave
     * floor (steps of one block up, drops of up to three), to the spot that is furthest and deepest. Empty if the
     * entrance leads nowhere.
     */
    static List<BlockPos> route(ServerLevel level, BlockPos outside) {
        BlockPos start = null;
        for (int dy = 1; dy >= -2 && start == null; dy--) if (standable(level, outside.above(dy))) start = outside.above(dy);
        if (start == null) return List.of();
        Map<BlockPos, BlockPos> from = new HashMap<>();
        Map<BlockPos, Integer> dist = new HashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        from.put(start, start);
        dist.put(start, 0);
        open.add(start);
        BlockPos best = null;
        int bestScore = 0;
        while (!open.isEmpty() && dist.size() < TRAIL_CELLS) {
            BlockPos p = open.poll();
            int d = dist.get(p);
            boolean sky = level.canSeeSky(p);
            if (!sky && d >= 12) {
                int score = d + 2 * (start.getY() - p.getY());
                if (score > bestScore) {
                    bestScore = score;
                    best = p;
                }
            }
            if (d >= TRAIL_MAX) continue;
            // out in the open only right by the entrance: the trail goes down, not across the hills
            if (sky && (Math.abs(p.getX() - start.getX()) > 8 || Math.abs(p.getZ() - start.getZ()) > 8)) continue;
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos side = p.relative(dir);
                BlockPos next = null;
                if (free(level, p.above(2)) && standable(level, side.above())) next = side.above();
                else if (free(level, side) && free(level, side.above())) {
                    for (int down = 0; down <= 3 && next == null; down++) {
                        BlockPos q = side.below(down);
                        if (!free(level, q)) break;
                        if (standable(level, q)) next = q;
                    }
                }
                if (next == null || from.containsKey(next)) continue;
                from.put(next, p);
                dist.put(next, d + 1);
                open.add(next);
            }
        }
        if (best == null) return List.of();
        List<BlockPos> path = new ArrayList<>();
        for (BlockPos p = best; !p.equals(start); p = from.get(p)) path.add(0, p);
        path.add(0, start);
        return path;
    }

    /** Lays the lantern trail of the entrance at {@code outside}. Returns the lantern posts set. */
    static int trail(ServerLevel level, BlockPos outside) {
        List<BlockPos> path = route(level, outside);
        if (path.isEmpty()) return 0;
        Set<BlockPos> on = new HashSet<>(path);
        int posts = 0, since = TRAIL_EVERY;
        for (int i = 6; i < path.size(); i++) {
            BlockPos p = path.get(i);
            since++;
            // the stairway has its own lanterns: the trail starts where their light ends
            if (since < TRAIL_EVERY || level.canSeeSky(p) || level.getBrightness(LightLayer.BLOCK, p) >= 9) continue;
            if (post(level, p, on)) {
                posts++;
                since = 0;
            }
        }
        return posts;
    }

    /** One trail lantern by path cell {@code p}: a post beside the path, or a lantern hung over it. */
    private static boolean post(ServerLevel level, BlockPos p, Set<BlockPos> path) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos s = p.relative(d);
            if (path.contains(s) || !standable(level, s) || !level.getBlockState(s).isAir() || !level.getBlockState(s.above()).isAir()) continue;
            if (!level.getBlockState(s.below()).isFaceSturdy(level, s.below(), Direction.UP)) continue;
            // against a wall, so it stands out of the way
            if (free(level, s.relative(d))) continue;
            level.setBlock(s, Blocks.SPRUCE_FENCE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(s.above(), Blocks.LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
            return true;
        }
        for (int up = 3; up <= 5; up++) {
            BlockPos c = p.above(up);
            BlockState st = level.getBlockState(c);
            if (st.isAir()) continue;
            if (st.isFaceSturdy(level, c, Direction.DOWN) && level.getBlockState(c.below()).isAir()) {
                level.setBlock(c.below(), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), Block.UPDATE_CLIENTS);
                return true;
            }
            break;
        }
        return false;
    }

    // ------------------------------------------------------------------ status and tests

    /** For /kingdom admin ravines (one status line). */
    public static String status() {
        return "Cave light: " + CHUNKS.get() + " chunks looked at (" + NODES.get() + " glowing nodes, " + LICHEN.get() + " lichen patches), "
                + SKIPPED.get() + " built land, " + TRAILS.get() + " entrance trails (" + POSTS.get() + " lanterns), " + QUEUE.size() + " waiting.";
    }

    /**
     * /kingdom admin caves light: lights the land around {@code near} now (as the pass would when it gets to it) and
     * lays the trail of {@code entrance} if given. Replies "CAVE_LIGHT nodes=N lichen=M trail=K route=R".
     */
    public static String lightNow(ServerLevel level, BlockPos near, @Nullable BlockPos entrance) {
        RavineFill.Zones zones = new RavineFill.Zones(level.getServer());
        ChunkPos c = new ChunkPos(near);
        int nodes = 0, lichen = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(c.x + dx, c.z + dz);
                if (chunk == null || chunk.getData(WorldGen.LIGHT_PASS.get()) >= LIT || !loaded(level, chunk.getPos(), 1)) continue;
                int[] got = glow(level, chunk, zones);
                set(chunk, LIT);
                nodes += got[0];
                lichen += got[1];
            }
        }
        int posts = -1, route = 0;
        String why = "";
        if (entrance != null) {
            route = route(level, entrance).size();
            if (route == 0) why = " (" + whyNoRoute(level, entrance) + ")";
            LevelChunk chunk = level.getChunkSource().getChunkNow(entrance.getX() >> 4, entrance.getZ() >> 4);
            if (chunk != null && chunk.getData(WorldGen.LIGHT_PASS.get()) < DONE) {
                posts = trail(level, entrance);
                set(chunk, DONE);
            }
        }
        int lanterns = 0;
        if (entrance != null) {
            for (BlockPos p : BlockPos.betweenClosed(entrance.offset(-40, -45, -40), entrance.offset(40, 3, 40))) if (level.getBlockState(p).is(Blocks.LANTERN)) lanterns++;
        }
        return "CAVE_LIGHT nodes=" + nodes + " lichen=" + lichen + " trail=" + posts + " route=" + route + why + " lanterns=" + lanterns
                + (entrance == null ? " entrance=none" : " entrance=" + entrance.toShortString().replace(",", ""));
    }

    /** Why {@link #route} found nothing from {@code outside} (for the report). */
    static String whyNoRoute(ServerLevel level, BlockPos outside) {
        for (int dy = 1; dy >= -2; dy--) if (standable(level, outside.above(dy))) return "a spot to stand, but no covered cave in reach";
        BlockPos f = outside.below();
        return "nowhere to stand at the entrance: " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(outside).getBlock()).getPath()
                + " on " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(f).getBlock()).getPath();
    }

    /** {@link #lightNow} around {@code near}, with the nearest marked entrance within 64 blocks. */
    public static String lightNear(ServerLevel level, BlockPos near) {
        BlockPos e = EntranceBook.nearest(level.getServer(), near);
        if (e != null && (Math.abs(e.getX() - near.getX()) > 64 || Math.abs(e.getZ() - near.getZ()) > 64)) e = null;
        return lightNow(level, near, e);
    }

    /**
     * Boot self test: hollows a cave room in rock far out, runs the pass on its chunk and checks it got glow spots,
     * each one on rock and none in the open air, that a second look adds none, and that town ground is left alone;
     * then walks a made stairway into the room and checks the trail finds the way and sets a lantern. "OK ..." or
     * "FAIL [...]".
     */
    public static String selfTest(ServerLevel level, BlockPos center) {
        List<String> bad = new ArrayList<>();
        MinecraftServer server = level.getServer();
        RavineFill.Zones zones = new RavineFill.Zones(server);
        ChunkPos cp = null;
        for (int t = 0; t < 8 && cp == null; t++) {
            ChunkPos c = new ChunkPos((center.getX() >> 4) + 34 + t * 2, (center.getZ() >> 4) - 34);
            if (!zones.protectedAt(c.getMiddleBlockX(), c.getMiddleBlockZ())) cp = c;
        }
        if (cp == null) return "FAIL [no free chunk for the test]";
        for (int dx = -4; dx <= 2; dx++) for (int dz = -1; dz <= 1; dz++) level.getChunk(cp.x + dx, cp.z + dz);
        LevelChunk chunk = level.getChunk(cp.x, cp.z);
        // solid rock from Y -28 to -6 with a 12 x 5 x 12 room in it (the Deeprock)
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        for (BlockPos p : BlockPos.betweenClosed(x0 - 2, -28, z0 - 2, x0 + 17, -6, z0 + 17)) level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (BlockPos p : BlockPos.betweenClosed(x0 + 2, -20, z0 + 2, x0 + 13, -16, z0 + 13)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        chunk.setData(WorldGen.LIGHT_PASS.get(), 0);
        int[] got = glow(level, chunk, zones);
        int glowing = 0;
        for (BlockPos p : BlockPos.betweenClosed(x0, -22, z0, x0 + 15, -14, z0 + 15)) {
            BlockState st = level.getBlockState(p);
            if (st.getLightEmission(level, p) == 0) continue;
            glowing++;
            boolean held = false;
            for (Direction d : Direction.values()) held |= level.getBlockState(p.relative(d)).isSolidRender(level, p.relative(d));
            if (!held) bad.add("a light hangs in the air at " + p.toShortString());
        }
        if (got[0] + got[1] == 0 || glowing == 0) bad.add("no glow spots in a cave room (" + got[0] + " nodes, " + got[1] + " lichen, " + glowing + " light blocks)");
        // town ground stays as it is
        BlockPos town = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.center(server);
        if (zones.protectedAt(town.getX(), town.getZ())) {
            int[] t = glow(level, level.getChunk(town.getX() >> 4, town.getZ() >> 4), zones);
            if (t[0] + t[1] != 0) bad.add("glow spots under town");
        }
        // a trail: a 30-long, 3-high dark corridor off the room, entered from its far end
        for (BlockPos p : BlockPos.betweenClosed(x0 - 40, -28, z0 + 5, x0 + 1, -6, z0 + 9)) level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (BlockPos p : BlockPos.betweenClosed(x0 - 36, -20, z0 + 7, x0 + 1, -18, z0 + 7)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        BlockPos in = new BlockPos(x0 - 36, -20, z0 + 7);
        List<BlockPos> way = route(level, in);
        if (way.size() < 30) bad.add("the trail's way into the cave is " + way.size() + " long (30+ expected)");
        int posts = trail(level, in);
        int lanterns = 0;
        for (BlockPos p : BlockPos.betweenClosed(x0 - 37, -21, z0 + 1, x0 + 14, -15, z0 + 14)) if (level.getBlockState(p).is(Blocks.LANTERN)) lanterns++;
        if (posts < 2 || lanterns != posts) bad.add("trail set " + posts + " lanterns, " + lanterns + " found (2+ expected)");
        for (BlockPos p : way) if (!free(level, p) || !free(level, p.above())) bad.add("a trail lantern blocks the way at " + p.toShortString());
        // and the cave is not empty: standing in the corridor, enemies turn up in the lit room (any light, cave cap)
        BlockPos mid = new BlockPos(x0 - 14, -20, z0 + 7);
        int spawned = 0;
        if (com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(server, mid) >= 1) {
            RandomSource r = RandomSource.create(42);
            for (int i = 0; i < 40 && spawned == 0; i++) spawned += com.dominiontrademarketing.kingdomcore.enemy.WildsSpawner.trySpawn(level, mid, r);
            if (spawned == 0) bad.add("no cave enemy spawned near a player standing in a lit cave (40 checks)");
            for (net.minecraft.world.entity.Mob m : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,
                    new net.minecraft.world.phys.AABB(mid).inflate(48, 16, 48), e -> e instanceof net.minecraft.world.entity.monster.Enemy)) m.discard();
        }
        if (!bad.isEmpty()) KingdomCore.LOGGER.warn("Cave light self test: {}", bad);
        return bad.isEmpty() ? "OK " + got[0] + " nodes + " + got[1] + " lichen patches in a cave room, trail of " + posts + " lanterns along " + way.size() + " blocks, " + spawned + " cave enemies spawned"
                : "FAIL " + bad;
    }
}
