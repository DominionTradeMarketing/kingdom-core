package com.dominiontrademarketing.kingdomcore.wild;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.land.Land;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Wild sites for land that was generated before the sites existed (or before they came closer together).
 * Person 2026-12-18: "the world generation feels so empty and dead". A survey of the live world found about half the
 * explored land older than the wild sites, so it had none at all.
 * <p>
 * Every cell of the wild sites' spread grid has one chunk where world generation would start a site. When that chunk
 * loads (not freshly generated: new land gets its sites from world generation) and it has no site, this works out the
 * site generation would put there ({@link WildSites#startAt}, same biome rules) and builds it into the existing land,
 * once the ground fits: all its chunks are loaded, nobody is within {@link #PLAYER_GAP} blocks to see it pop in, the
 * ground is fairly flat and dry, it is past the town's outskirts and on nobody's land (town, spawn, boss gates,
 * kingdoms), no player has built there (no beds, chests, crafting blocks or torches) and players haven't spent long
 * there. The site is saved with the chunk like a generated one. Each grid cell is decided once (saved).
 */
public final class OldLandSites {
    /** No site this close to the town centre (the outskirts ring belongs to the town). */
    static final int TOWN_GAP = 320;
    /** Nobody this close when a site is built, so it never appears in front of someone. */
    static final int PLAYER_GAP = 40;
    /** Highest and lowest ground under a site may differ by this much. */
    static final int MAX_SLOPE = 5;
    /** Chunks players spent this long in (ticks, 20 minutes) count as someone's home. */
    static final long LIVED_IN = 20L * 60 * 20;
    /** Server time per tick for deciding cells. */
    static final long BUDGET_NANOS = 4_000_000L;

    /** Grid cells (by their start chunk) waiting for their land to be ready. Main thread only. */
    private static final Map<Long, Long> PENDING = new LinkedHashMap<>();
    /** Counts since the server started, for /kingdom admin wild oldland. */
    static int placed, skipped, waiting;
    @Nullable static String lastPlaced;

    private OldLandSites() {}

    static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        ChunkPos c = chunk.getPos();
        RandomSpreadStructurePlacement spread = spread(level);
        if (spread == null) return;
        long seed = level.getChunkSource().getGeneratorState().getLevelSeed();
        ChunkPos start = spread.getPotentialStructureChunk(seed, c.x, c.z);
        if (!start.equals(c)) return;
        Done done = Done.get(level.getServer());
        if (done.cells.contains(c.toLong())) return;
        if (event.isNewChunk()) {
            // world generation already decided this cell
            done.mark(c.toLong());
            return;
        }
        PENDING.put(c.toLong(), level.getGameTime());
    }

    static void onTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty() || event.getServer().getTickCount() % 10 != 0) return;
        ServerLevel level = event.getServer().overworld();
        long end = System.nanoTime() + BUDGET_NANOS;
        waiting = 0;
        for (var it = PENDING.entrySet().iterator(); it.hasNext() && System.nanoTime() < end;) {
            long key = it.next().getKey();
            ChunkPos c = new ChunkPos(key);
            if (level.getChunkSource().getChunkNow(c.x, c.z) == null) {
                it.remove(); // unloaded: it comes back when the chunk loads again
                continue;
            }
            Result r = tryPlace(level, c, false);
            if (r == Result.WAIT) {
                waiting++;
                continue;
            }
            it.remove();
            Done.get(level.getServer()).mark(key);
            if (r == Result.PLACED) placed++;
            else skipped++;
        }
    }

    enum Result { PLACED, NONE, WAIT }

    @Nullable
    static RandomSpreadStructurePlacement spread(ServerLevel level) {
        var set = set(level);
        return set != null && set.placement() instanceof RandomSpreadStructurePlacement s ? s : null;
    }

    @Nullable
    static net.minecraft.world.level.levelgen.structure.StructureSet set(ServerLevel level) {
        return level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "wild_sites"));
    }

    /**
     * Builds the site that world generation would start in grid chunk {@code c}, if the land there allows it.
     * {@code test} skips the player, lived-in, slope and player-build checks (the boot check rebuilds a generated site
     * over itself, with fake players standing around).
     */
    static Result tryPlace(ServerLevel level, ChunkPos c, boolean test) {
        var set = set(level);
        if (set == null) return Result.NONE;
        LevelChunk home = level.getChunkSource().getChunkNow(c.x, c.z);
        if (home == null) return Result.WAIT;
        for (var e : set.structures()) {
            StructureStart have = home.getStartForStructure(e.structure().value());
            if (have != null && have.isValid()) return Result.NONE;
        }
        StructureStart start = null;
        net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.Structure> which = null;
        for (var e : set.structures()) {
            start = WildSites.startAt(level, set, c, e.structure());
            if (start != null) {
                which = e.structure();
                break;
            }
        }
        if (start == null) return Result.NONE;
        BoundingBox bb = start.getBoundingBox();
        BlockPos mid = new BlockPos(bb.getCenter().getX(), 0, bb.getCenter().getZ());

        // past the outskirts and on nobody's land
        BlockPos town = EnemySpawns.center(level.getServer());
        if (Math.hypot(mid.getX() - town.getX(), mid.getZ() - town.getZ()) < TOWN_GAP) return Result.NONE;
        for (int[] corner : corners(bb, 8)) {
            if (Land.ownerAt(level.getServer(), level.dimension(), new BlockPos(corner[0], 64, corner[1])) != null) return Result.NONE;
        }
        // nor beside a kingdom: a site there would be taken away again (kingdom/KingdomClearing)
        if (com.dominiontrademarketing.kingdomcore.kingdom.KingdomClearing.nearKingdom(level.getServer(),
                level.dimension().location().toString(), bb.minX(), bb.minZ(), bb.maxX(), bb.maxZ())) return Result.NONE;
        // every chunk it touches is loaded
        ChunkPos min = new ChunkPos(bb.minX() >> 4, bb.minZ() >> 4), max = new ChunkPos(bb.maxX() >> 4, bb.maxZ() >> 4);
        List<LevelChunk> chunks = new ArrayList<>();
        for (int x = min.x; x <= max.x; x++) {
            for (int z = min.z; z <= max.z; z++) {
                LevelChunk ch = level.getChunkSource().getChunkNow(x, z);
                if (ch == null) return Result.WAIT;
                if (!test && ch.getInhabitedTime() > LIVED_IN) return Result.NONE;
                chunks.add(ch);
            }
        }
        if (!test) {
            for (ServerPlayer p : level.players()) {
                double dx = Math.max(0, Math.max(bb.minX() - p.getX(), p.getX() - bb.maxX()));
                double dz = Math.max(0, Math.max(bb.minZ() - p.getZ(), p.getZ() - bb.maxZ()));
                if (dx * dx + dz * dz < PLAYER_GAP * PLAYER_GAP) return Result.WAIT;
            }
        }
        // the real ground: fairly flat and dry; the site sits where the ground really is (not where noise says)
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        List<Integer> heights = new ArrayList<>();
        for (int x = bb.minX(); x <= bb.maxX(); x += 2) {
            for (int z = bb.minZ(); z <= bb.maxZ(); z += 2) {
                int y = groundAt(level, x, z);
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
                heights.add(y);
                if (!level.getFluidState(new BlockPos(x, y, z)).isEmpty() || !level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty()) {
                    if (!test) return Result.NONE;
                }
            }
        }
        if (!test && hi - lo > MAX_SLOPE) return Result.NONE;
        if (!test && playerMade(level, bb, lo, hi)) return Result.NONE;
        heights.sort(null);
        int ground = heights.get(heights.size() / 2);
        int noise = level.getChunkSource().getGenerator().getFirstFreeHeight(mid.getX(), mid.getZ(),
                Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
        int dy = ground - noise;
        if (dy != 0) {
            for (var piece : start.getPieces()) piece.move(0, dy, 0);
            start = new StructureStart(start.getStructure(), start.getChunkPos(), start.getReferences(),
                    new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(start.getPieces()));
            bb = start.getBoundingBox();
        }

        var gen = level.getChunkSource().getGenerator();
        long startKey = c.toLong();
        for (LevelChunk ch : chunks) {
            ChunkPos cp = ch.getPos();
            start.placeInChunk(level, level.structureManager(), gen, level.getRandom(),
                    new BoundingBox(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
                            cp.getMaxBlockX(), level.getMaxBuildHeight(), cp.getMaxBlockZ()), cp);
            ch.addReferenceForStructure(which.value(), startKey);
            ch.setUnsaved(true);
        }
        home.setStartForStructure(which.value(), start);
        home.setUnsaved(true);
        support(level, bb);
        lastPlaced = which.unwrapKey().map(k -> k.location().getPath()).orElse("?") + " at " + bb.getCenter().getX() + " " + bb.getCenter().getZ();
        KingdomCore.LOGGER.info("Wild site built into old land: {}", lastPlaced);
        return Result.PLACED;
    }

    /** The first block a player would stand on (y above it), under trees, leaves, plants and snow layers. */
    static int groundAt(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
        while (p.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(p);
            if (!(s.isAir() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.canBeReplaced() || s.is(Blocks.SNOW)
                    || s.is(BlockTags.FLOWERS) || s.is(Blocks.VINE) || s.is(Blocks.BAMBOO))) break;
            p.move(0, -1, 0);
        }
        return p.getY() + 1;
    }

    /** Corners and middle of a box grown by {@code grow}. */
    private static int[][] corners(BoundingBox bb, int grow) {
        int x0 = bb.minX() - grow, x1 = bb.maxX() + grow, z0 = bb.minZ() - grow, z1 = bb.maxZ() + grow;
        return new int[][] {{x0, z0}, {x0, z1}, {x1, z0}, {x1, z1}, {(x0 + x1) / 2, (z0 + z1) / 2}};
    }

    /** True if something a player places is in the box near the ground (beds, chests, crafting blocks, torches...). */
    static boolean playerMade(ServerLevel level, BoundingBox bb, int lo, int hi) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = bb.minX(); x <= bb.maxX(); x++) {
            for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                for (int y = lo - 4; y <= hi + 8; y++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (s.isAir()) continue;
                    if (s.is(BlockTags.BEDS) || s.is(Blocks.CHEST) || s.is(Blocks.BARREL) || s.is(Blocks.CRAFTING_TABLE)
                            || s.is(Blocks.FURNACE) || s.is(Blocks.TORCH) || s.is(Blocks.WALL_TORCH) || s.is(BlockTags.DOORS)
                            || s.is(BlockTags.SIGNS) || s.is(Blocks.TRAPPED_CHEST) || s.is(BlockTags.SHULKER_BOXES)) return true;
                }
            }
        }
        return false;
    }

    /**
     * World generation blends sites into the ground; built into finished land they can sit on a dip. Fills air or water
     * under the site's lowest solid blocks down to the ground (at most 6) so nothing floats.
     */
    static void support(ServerLevel level, BoundingBox bb) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = bb.minX(); x <= bb.maxX(); x++) {
            for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                p.set(x, bb.minY(), z);
                BlockState bottom = level.getBlockState(p);
                if (bottom.isAir() || !bottom.isCollisionShapeFullBlock(level, p)) continue;
                for (int i = 1; i <= 6; i++) {
                    p.set(x, bb.minY() - i, z);
                    BlockState below = level.getBlockState(p);
                    if (!below.isAir() && below.getFluidState().isEmpty() && !below.canBeReplaced()) break;
                    level.setBlock(p, i == 1 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState(), 2 | 16);
                }
            }
        }
    }

    /**
     * Boot check: takes a generated site's start off its chunk (as if the land were older than the sites), then the
     * old-land builder must put the same kind of site back there, saved with the chunk like world generation does, with
     * its Wild Cache; a grid chunk that already has a site gets nothing more; a decided cell is saved. Null when fine.
     */
    @Nullable
    static String selfTest(ServerLevel level, BlockPos center) {
        var set = set(level);
        var spread = spread(level);
        if (set == null || spread == null) return "no wild_sites spread placement";
        long seed = level.getChunkSource().getGeneratorState().getLevelSeed();
        BlockPos town = EnemySpawns.center(level.getServer());
        for (int gx = -6; gx <= 6; gx++) {
            for (int gz = -6; gz <= 6; gz++) {
                ChunkPos c = spread.getPotentialStructureChunk(seed, (center.getX() >> 4) + gx * spread.spacing(), (center.getZ() >> 4) + gz * spread.spacing());
                if (Math.hypot(c.getMiddleBlockX() - town.getX(), c.getMiddleBlockZ() - town.getZ()) < TOWN_GAP + 64) continue;
                StructureStart found = null;
                for (var e : set.structures()) {
                    if (WildSites.startAt(level, set, c, e.structure()) != null) {
                        found = WildSites.startAt(level, set, c, e.structure());
                        break;
                    }
                }
                if (found == null) continue;
                BoundingBox bb = found.getBoundingBox();
                if (Land.ownerAt(level.getServer(), level.dimension(), bb.getCenter()) != null) continue;
                List<ChunkPos> forced = new ArrayList<>();
                ChunkPos.rangeClosed(new ChunkPos((bb.minX() >> 4) - 1, (bb.minZ() >> 4) - 1), new ChunkPos((bb.maxX() >> 4) + 1, (bb.maxZ() >> 4) + 1))
                        .forEach(cp -> {
                            level.setChunkForced(cp.x, cp.z, true);
                            forced.add(cp);
                        });
                try {
                    LevelChunk home = level.getChunk(c.x, c.z);
                    var structure = found.getStructure();
                    StructureStart natural = home.getStartForStructure(structure);
                    if (natural == null || !natural.isValid()) return "world generation made no site at grid chunk " + c + " where the search finds one";
                    if (tryPlace(level, c, true) != Result.NONE) return "a grid chunk that already has a site got another one";
                    // as if this land were made before the sites existed
                    Map<net.minecraft.world.level.levelgen.structure.Structure, StructureStart> starts = new java.util.HashMap<>(home.getAllStarts());
                    starts.remove(structure);
                    home.setAllStarts(starts);
                    Result r = tryPlace(level, c, true);
                    if (r != Result.PLACED) return "no site built at grid chunk " + c + " (" + r + ")";
                    StructureStart rebuilt = home.getStartForStructure(structure);
                    if (rebuilt == null || !rebuilt.isValid()) return "the built site isn't saved with its chunk";
                    BoundingBox nb = rebuilt.getBoundingBox();
                    long caches = WildSites.cachesNear(level, nb.getCenter(), 40).stream()
                            .filter(be -> nb.inflatedBy(2).isInside(be.getBlockPos())).count();
                    if (caches < 1) return "the built site has no Wild Cache";
                    Done d = new Done();
                    d.mark(c.toLong());
                    Done back = Done.load(d.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
                    if (!back.cells.contains(c.toLong())) return "decided cells aren't saved";
                    KingdomCore.LOGGER.info("Old-land site check: rebuilt {} at {}", lastPlaced, c);
                    return null;
                } finally {
                    for (ChunkPos cp : forced) level.setChunkForced(cp.x, cp.z, false);
                }
            }
        }
        return "no grid chunk with a site near the test spot";
    }

    public static Component adminInfo(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        var spread = spread(level);
        if (spread == null) return Component.literal("The wild sites aren't set up in this world.");
        return Component.literal("Old-land sites since start: " + placed + " built, " + skipped + " cells without one, " + waiting
                + " waiting (" + PENDING.size() + " queued). Grid every " + spread.spacing() + " chunks. Cells decided in this world: "
                + Done.get(level.getServer()).cells.size() + (lastPlaced == null ? "" : ". Last: " + lastPlaced));
    }

    /** Grid cells already decided (by their start chunk), saved with the world. */
    static final class Done extends SavedData {
        static final String FILE = "kingdom_core_wild_old_land";
        final LongOpenHashSet cells = new LongOpenHashSet();

        static Done get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Done::new, Done::load, null), FILE);
        }

        static Done load(CompoundTag tag, HolderLookup.Provider registries) {
            Done d = new Done();
            for (long l : tag.getLongArray("cells")) d.cells.add(l);
            return d;
        }

        void mark(long cell) {
            if (cells.add(cell)) setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.put("cells", new LongArrayTag(cells.toLongArray()));
            return tag;
        }
    }
}
