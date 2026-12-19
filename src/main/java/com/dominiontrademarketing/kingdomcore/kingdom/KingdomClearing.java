package com.dominiontrademarketing.kingdomcore.kingdom;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.wild.WildCacheBlockEntity;
import com.dominiontrademarketing.kingdomcore.wild.WildSites;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;

/**
 * Keeps wild sites off a kingdom. Play test 2026-12-18: a guarded wild site stood right beside the person's wall
 * ("are you fixing these structures generated on my kingdom"). A wild site (ruin, camp, crypt with a Wild Cache and
 * guards) whose box reaches a kingdom's walled land, or within {@link #GAP} blocks of it, is taken away: its blocks
 * go, the ground is put back level with the land around it, its guards leave and the site is forgotten by its
 * chunks, so nothing rebuilds it and it leaves the maps. This also covers a kingdom founded next to a site, and a
 * kingdom whose land grows up to one at a tier-up.
 * <p>
 * Chests, barrels and other containers a player put inside the site are left standing.
 */
public final class KingdomClearing {
    /** Wild sites keep this far from a kingdom's wall band. */
    public static final int GAP = 32;
    /** Guards within this of the site's box leave with it. */
    static final int GUARD_REACH = 24;

    private KingdomClearing() {}

    /** True when the box (x0..x1, z0..z1) is on or within {@link #GAP} blocks of any kingdom's walled land. */
    public static boolean nearKingdom(MinecraftServer server, String dim, int x0, int z0, int x1, int z1) {
        Area box = Area.box(dim, x0, z0, x1, z1);
        for (Clan clan : KingdomData.get(server).clans().values()) {
            Area land = clan.walledLand();
            if (land != null && land.dim().equals(dim) && land.grow(GAP).intersects(box)) return true;
        }
        return false;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 200 != 71) return;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (clan.heart == null || !clan.heartDim.equals(Level.OVERWORLD.location().toString())) continue;
            if (clear(level, clan) > 0) return; // one kingdom's sites per pass
        }
    }

    /** Takes away every wild site on or too near this kingdom whose chunks are loaded. Returns how many went. */
    public static int clear(ServerLevel level, Clan clan) {
        Area land = clan.walledLand();
        if (land == null) return 0;
        Area keepOut = land.grow(GAP);
        var set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "wild_sites"));
        if (set == null) return 0;
        List<Structure> kinds = new ArrayList<>();
        for (var e : set.structures()) kinds.add(e.structure().value());
        // every site that touches a loaded chunk of the keep-out area, by the chunk it starts in
        Map<Long, Structure> found = new HashMap<>();
        for (int cx = keepOut.minX() >> 4; cx <= keepOut.maxX() >> 4; cx++) {
            for (int cz = keepOut.minZ() >> 4; cz <= keepOut.maxZ() >> 4; cz++) {
                LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                if (ch == null) continue;
                for (Structure s : kinds) {
                    for (long key : ch.getReferencesForStructure(s)) found.put(key, s);
                    if (ch.getStartForStructure(s) != null) found.put(ch.getPos().toLong(), s);
                }
            }
        }
        int gone = 0;
        for (Map.Entry<Long, Structure> f : found.entrySet()) {
            ChunkPos home = new ChunkPos(f.getKey());
            LevelChunk hc = level.getChunkSource().getChunkNow(home.x, home.z);
            if (hc == null) continue;
            StructureStart start = hc.getStartForStructure(f.getValue());
            if (start == null || !start.isValid()) continue;
            BoundingBox bb = start.getBoundingBox();
            if (!keepOut.intersects(Area.box(keepOut.dim(), bb.minX(), bb.minZ(), bb.maxX(), bb.maxZ()))) continue;
            if (remove(level, hc, f.getValue(), bb)) {
                gone++;
                KingdomCore.LOGGER.info("Clan {}: wild site at {} {} {} taken away (too close to the kingdom)", clan.name,
                        bb.getCenter().getX(), bb.getCenter().getY(), bb.getCenter().getZ());
            }
        }
        return gone;
    }

    /** Takes one site away. False (nothing touched) while any chunk it needs isn't loaded. */
    static boolean remove(ServerLevel level, LevelChunk home, Structure kind, BoundingBox bb) {
        List<LevelChunk> chunks = new ArrayList<>();
        for (int cx = (bb.minX() - 2) >> 4; cx <= (bb.maxX() + 2) >> 4; cx++) {
            for (int cz = (bb.minZ() - 2) >> 4; cz <= (bb.maxZ() + 2) >> 4; cz++) {
                LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                if (ch == null) return false;
                chunks.add(ch);
            }
        }
        // the guards go first, so none is left standing in the rubble
        AABB reach = new AABB(bb.minX() - GUARD_REACH, level.getMinBuildHeight(), bb.minZ() - GUARD_REACH,
                bb.maxX() + 1 + GUARD_REACH, level.getMaxBuildHeight(), bb.maxZ() + 1 + GUARD_REACH);
        for (Mob m : level.getEntitiesOfClass(Mob.class, reach, e -> e.getTags().contains(WildSites.GUARD_TAG))) m.discard();

        // the land's height just outside the box, on each side
        int w = bb.maxX() - bb.minX() + 1, d = bb.maxZ() - bb.minZ() + 1;
        int[] north = new int[w], south = new int[w], west = new int[d], east = new int[d];
        for (int i = 0; i < w; i++) {
            north[i] = groundAt(level, bb.minX() + i, bb.minZ() - 2);
            south[i] = groundAt(level, bb.minX() + i, bb.maxZ() + 2);
        }
        for (int j = 0; j < d; j++) {
            west[j] = groundAt(level, bb.minX() - 2, bb.minZ() + j);
            east[j] = groundAt(level, bb.maxX() + 2, bb.minZ() + j);
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < d; j++) {
                // nearer sides count for more, so the patch runs smoothly into the land on every side
                double wn = 1.0 / (j + 2), ws = 1.0 / (d - j + 1), ww = 1.0 / (i + 2), we = 1.0 / (w - i + 1);
                int ground = (int) Math.round((north[i] * wn + south[i] * ws + west[j] * ww + east[j] * we) / (wn + ws + ww + we));
                int x = bb.minX() + i, z = bb.minZ() + j;
                int top = Math.max(bb.maxY(), level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
                for (int y = top; y >= bb.minY(); y--) {
                    BlockState was = level.getBlockState(p.set(x, y, z));
                    BlockEntity be = was.hasBlockEntity() ? level.getBlockEntity(p) : null;
                    if (be != null && !(be instanceof WildCacheBlockEntity)) continue; // a player's chest stays
                    BlockState now;
                    if (y >= ground) now = Blocks.AIR.defaultBlockState();
                    else if (natural(was)) continue;
                    else if (y == ground - 1) now = Blocks.GRASS_BLOCK.defaultBlockState();
                    else now = y >= ground - 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
                    if (was != now && !(was.isAir() && now.isAir())) level.setBlock(p, now, 2 | 16);
                }
                // the old top soil, where the site stood on it
                BlockState surface = level.getBlockState(p.set(x, ground - 1, z));
                if (surface.is(Blocks.DIRT)) level.setBlock(p, Blocks.GRASS_BLOCK.defaultBlockState(), 2 | 16);
            }
        }
        // the chunks forget the site: nothing treats this spot as one, and nothing builds it again
        long key = home.getPos().toLong();
        Map<Structure, StructureStart> starts = new HashMap<>(home.getAllStarts());
        starts.remove(kind);
        home.setAllStarts(starts);
        home.setUnsaved(true);
        for (LevelChunk ch : chunks) {
            Map<Structure, LongSet> refs = new HashMap<>();
            for (Map.Entry<Structure, LongSet> e : ch.getAllReferences().entrySet()) {
                LongSet keys = new LongOpenHashSet(e.getValue());
                if (e.getKey() == kind) keys.remove(key);
                if (!keys.isEmpty()) refs.put(e.getKey(), keys);
            }
            ch.setAllReferences(refs);
            ch.setUnsaved(true);
        }
        return true;
    }

    /**
     * Boot check: takes away the generated site furthest from {@code center} in the grid around it, as if a kingdom
     * stood beside it. Its chunks must forget it, its Wild Cache must be gone and nothing of it may stand above the
     * land around. Null when fine.
     */
    @javax.annotation.Nullable
    public static String selfTest(ServerLevel level, BlockPos center) {
        var set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "wild_sites"));
        if (set == null || !(set.placement() instanceof net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement spread)) {
            return "no wild_sites spread placement";
        }
        long seed = level.getChunkSource().getGeneratorState().getLevelSeed();
        ChunkPos best = null;
        Structure kind = null;
        double far = -1;
        for (int gx = -3; gx <= 3; gx++) {
            for (int gz = -3; gz <= 3; gz++) {
                ChunkPos c = spread.getPotentialStructureChunk(seed, (center.getX() >> 4) + gx * spread.spacing(), (center.getZ() >> 4) + gz * spread.spacing());
                var chunk = level.getChunk(c.x, c.z, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS, true);
                for (var e : set.structures()) {
                    StructureStart s = chunk.getStartForStructure(e.structure().value());
                    double dist = Math.hypot(c.getMiddleBlockX() - center.getX(), c.getMiddleBlockZ() - center.getZ());
                    if (s != null && s.isValid() && dist > far) {
                        far = dist;
                        best = c;
                        kind = e.structure().value();
                    }
                }
            }
        }
        if (best == null) return null; // no site in reach of this world's spawn: nothing to try it on
        StructureStart start = level.getChunk(best.x, best.z).getStartForStructure(kind);
        if (start == null) return "the site's start is gone once its chunk is finished";
        BoundingBox bb = start.getBoundingBox();
        for (int cx = (bb.minX() - 2) >> 4; cx <= (bb.maxX() + 2) >> 4; cx++) {
            for (int cz = (bb.minZ() - 2) >> 4; cz <= (bb.maxZ() + 2) >> 4; cz++) level.getChunk(cx, cz);
        }
        LevelChunk home = level.getChunk(best.x, best.z);
        if (!remove(level, home, kind, bb)) return "site at " + bb.getCenter().toShortString() + " not removed (chunks not loaded)";
        StructureStart left = home.getStartForStructure(kind);
        if (left != null && left.isValid()) return "the chunk still has the site's start";
        int highest = Integer.MIN_VALUE;
        for (int x = bb.minX() - 2; x <= bb.maxX() + 2; x++) {
            highest = Math.max(highest, Math.max(groundAt(level, x, bb.minZ() - 2), groundAt(level, x, bb.maxZ() + 2)));
        }
        for (int z = bb.minZ() - 2; z <= bb.maxZ() + 2; z++) {
            highest = Math.max(highest, Math.max(groundAt(level, bb.minX() - 2, z), groundAt(level, bb.maxX() + 2, z)));
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = bb.minX(); x <= bb.maxX(); x++) {
            for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                if (!level.getChunk(x >> 4, z >> 4).getReferencesForStructure(kind).isEmpty()
                        && level.getChunk(x >> 4, z >> 4).getReferencesForStructure(kind).contains(best.toLong())) {
                    return "chunk " + (x >> 4) + " " + (z >> 4) + " still points at the site";
                }
                for (int y = bb.minY(); y <= bb.maxY(); y++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (level.getBlockEntity(p) instanceof WildCacheBlockEntity) return "its Wild Cache is still at " + p.toShortString();
                    if (y >= highest && !s.isAir()) return "something still stands at " + p.toShortString() + " (" + s.getBlock().getName().getString() + ")";
                    if (y < highest && !s.isAir() && !natural(s) && s.getFluidState().isEmpty()) {
                        return "site block left in the ground at " + p.toShortString() + " (" + s.getBlock().getName().getString() + ")";
                    }
                }
            }
        }
        KingdomCore.LOGGER.info("Kingdom clearing check: wild site at {} taken away cleanly", bb.getCenter().toShortString());
        return null;
    }

    /** The first free height over real ground (trees, plants and snow don't count). */
    static int groundAt(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
        while (p.getY() > level.getMinBuildHeight()) {
            if (natural(level.getBlockState(p))) break;
            p.move(0, -1, 0);
        }
        return p.getY() + 1;
    }

    /** Ground the world made: soil, stone, sand, gravel. Anything else under the surface is the site's and is replaced. */
    static boolean natural(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.CLAY) || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.SNOW_BLOCK)
                || s.is(BlockTags.ICE) || s.is(Blocks.CALCITE) || s.is(Blocks.BEDROCK);
    }
}
