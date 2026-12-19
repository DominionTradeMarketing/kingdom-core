package com.dominiontrademarketing.kingdomcore.wild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.mining.MiningContent;
import com.dominiontrademarketing.kingdomcore.rules.DepthLayers.Layer;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.rules.WildSettings;
import com.dominiontrademarketing.kingdomcore.rules.WildSettings.Site;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.dominiontrademarketing.kingdomcore.world.Depths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Underground finds (thread "Revamp everything underground", plan step 4): small Wild Cache sites built in caves as
 * players explore them, so they show up in old land too (no world reset). Like Wynncraft's cave rewards and Deep Rock
 * Galactic's "something down here" moments: a reason to take the side tunnel.
 * <ul>
 * <li>Delver's Cache: a lost miner's stash under a lantern. Quiet (no guards).</li>
 * <li>Miner Camp: a lit camp (lantern posts, rails, bedroll) that doubles as a landmark. Guarded.</li>
 * <li>Crystal Grotto: amethyst and gem ore in the walls round a cache, deep down. Guarded.</li>
 * </ul>
 * The world is cut into {@link #CELL}-block squares per depth layer; each square gets at most one find, picked by a
 * hash of the square (so it doesn't depend on who walks in first) and the sites' layer weights in wild.json. A find is
 * built out of sight, {@link #MIN_DIST}..{@link #MAX_DIST} blocks from an underground player, on a flat floor. Not
 * under town (ring 0): the Deep Mine lives there. Caches, guards, shares and journal pages are the Wild Cache's own
 * ({@link WildSites}).
 */
public final class CaveFinds {
    /** Square size (blocks) that gets at most one find per depth layer. */
    static final int CELL = 64;
    /** Chance (percent) a square has a find at all (Draft). */
    static final int CHANCE = 55;
    static final int MIN_DIST = 10, MAX_DIST = 26;
    /** Spot searches per square before it is given up on. */
    static final int TRIES = 6;
    private static final Random RANDOM = new Random();
    /** Failed searches per square this session (not saved: a restart may try again). */
    private static final Map<Long, Integer> MISSES = new HashMap<>();

    private CaveFinds() {}

    @Nullable
    public static Layer layer(String id) {
        for (Layer l : Layer.values()) if (l != Layer.SURFACE && l.id.equals(id)) return l;
        return null;
    }

    /** The square key for a block column and layer. */
    static long key(int x, int z, Layer layer) {
        long cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        return (cx & 0x3FFFFFL) << 34 | (cz & 0x3FFFFFL) << 4 | layer.ordinal();
    }

    /** A stable mix of the square key and the world seed. */
    static long mix(long key, long seed) {
        long h = key * 0x9E3779B97F4A7C15L ^ seed;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ h >>> 29;
    }

    /** Which find this square of this layer holds, or null for none. Same answer every time for a world. */
    @Nullable
    static Site pick(WildSettings s, long key, long seed, Layer layer) {
        long h = mix(key, seed);
        if (Math.floorMod(h, 100) >= CHANCE) return null;
        int total = 0;
        List<Site> finds = new ArrayList<>(s.underground());
        finds.sort((a, b) -> a.id().compareTo(b.id())); // a fixed order, so the pick never shifts
        for (Site site : finds) total += site.weight(layer.id);
        if (total <= 0) return null;
        int roll = (int) Math.floorMod(h >>> 20, (long) total);
        for (Site site : finds) {
            roll -= site.weight(layer.id);
            if (roll < 0) return site;
        }
        return null;
    }

    // ------------------------------------------------------------ while exploring

    /** Every 2 seconds: maybe build the find of the square an underground player is in. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 40 != 21) return;
        ServerLevel level = server.overworld();
        WildSettings s = WildSites.settings();
        if (s.underground().isEmpty()) return;
        Done done = Done.get(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level() != level || p.isSpectator() || DungeonManager.isInRun(p.getUUID())) continue;
            BlockPos pos = p.blockPosition();
            Layer layer = Depths.layerAt(level, pos);
            if (layer == Layer.SURFACE) continue;
            long key = key(pos.getX(), pos.getZ(), layer);
            if (done.has(key)) continue;
            if (EnemySpawns.ringTierAt(server, pos) < 1) {
                done.add(key); // under town: the Deep Mine's ground
                continue;
            }
            Site site = pick(s, key, level.getSeed(), layer);
            if (site == null) {
                done.add(key);
                continue;
            }
            BlockPos at = spot(level, p, layer, size(site), true);
            if (at == null) {
                int miss = MISSES.merge(key, 1, Integer::sum);
                if (miss >= TRIES) {
                    done.add(key);
                    MISSES.remove(key);
                }
                continue;
            }
            build(level, site, at, p.getDirection().getOpposite());
            done.add(key);
            MISSES.remove(key);
            KingdomCore.LOGGER.info("Underground find {} built at {} ({})", site.id(), at.toShortString(), layer.id);
        }
    }

    /** Half the width of the flat floor a find needs. */
    static int size(Site site) {
        return site.guarded() ? 2 : 1;
    }

    /**
     * A flat floor near the player in the same layer: solid under every block of a (2r+1) square, three blocks of
     * open air over it, no water or lava. Out of the player's sight first ({@code hidden}), so it isn't seen popping in.
     */
    @Nullable
    static BlockPos spot(ServerLevel level, ServerPlayer p, Layer layer, int r, boolean hidden) {
        BlockPos from = p.blockPosition();
        Vec3 eye = p.getEyePosition();
        for (int i = 0; i < 64; i++) {
            double a = RANDOM.nextDouble() * Math.PI * 2;
            int d = MIN_DIST + RANDOM.nextInt(MAX_DIST - MIN_DIST + 1);
            int x = from.getX() + (int) Math.round(Math.cos(a) * d), z = from.getZ() + (int) Math.round(Math.sin(a) * d);
            for (int dy = 6; dy >= -8; dy--) {
                BlockPos c = new BlockPos(x, from.getY() + dy, z);
                if (!fits(level, c, r)) continue;
                if (Depths.layerAt(level, c) != layer) break;
                if (hidden && i < 48 && seen(level, eye, c, p)) break;
                return c;
            }
        }
        return null;
    }

    /** Whether {@code c} is the middle of a flat, dry, open floor (2r+1 wide, 3 high). */
    static boolean fits(ServerLevel level, BlockPos c, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                BlockPos f = c.offset(dx, 0, dz);
                if (!level.hasChunkAt(f)) return false;
                BlockState below = level.getBlockState(f.below());
                if (!below.isSolidRender(level, f.below()) || below.getBlock() instanceof net.minecraft.world.level.block.EntityBlock) return false;
                for (int h = 0; h < 3; h++) {
                    BlockPos air = f.above(h);
                    if (!level.getBlockState(air).isAir() || !level.getFluidState(air).isEmpty()) return false;
                }
            }
        }
        return true;
    }

    private static boolean seen(ServerLevel level, Vec3 eye, BlockPos c, ServerPlayer p) {
        Vec3 to = Vec3.atCenterOf(c.above());
        return level.clip(new ClipContext(eye, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    // ------------------------------------------------------------ building

    /** Builds a find with its cache at {@code at} (a spot where {@link #fits}). Returns the cache. */
    @Nullable
    static WildCacheBlockEntity build(ServerLevel level, Site site, BlockPos at, Direction facing) {
        Direction face = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        switch (site.id()) {
            case "miner_camp" -> camp(level, at, face);
            case "crystal_grotto" -> grotto(level, at);
            default -> stash(level, at, face);
        }
        level.setBlock(at, WildBlocks.WILD_CACHE.get().defaultBlockState().setValue(WildCacheBlock.FACING, face), Block.UPDATE_ALL);
        if (!(level.getBlockEntity(at) instanceof WildCacheBlockEntity be)) return null;
        be.setSite(site.id());
        return be;
    }

    /** Delver's Cache: a lantern on a post beside the stash, a little gravel. */
    private static void stash(ServerLevel level, BlockPos at, Direction face) {
        Direction side = face.getClockWise();
        BlockPos post = at.relative(side);
        put(level, post, Blocks.COBBLESTONE_WALL.defaultBlockState());
        put(level, post.above(), Blocks.LANTERN.defaultBlockState());
        floor(level, at.relative(side.getOpposite()).below(), Blocks.GRAVEL.defaultBlockState());
        floor(level, at.relative(face).below(), Blocks.COARSE_DIRT.defaultBlockState());
    }

    /** Miner Camp: lantern posts on two corners (a light you can see down the tunnel), rails, a bedroll, a barrel. */
    private static void camp(ServerLevel level, BlockPos at, Direction face) {
        Direction side = face.getClockWise();
        for (BlockPos post : new BlockPos[] {at.relative(face, 2).relative(side, 2), at.relative(face.getOpposite(), 2).relative(side.getOpposite(), 2)}) {
            put(level, post, Blocks.SPRUCE_FENCE.defaultBlockState());
            put(level, post.above(), Blocks.SPRUCE_FENCE.defaultBlockState());
            put(level, post.above(2), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
        }
        RailShape shape = side.getAxis() == Direction.Axis.X ? RailShape.EAST_WEST : RailShape.NORTH_SOUTH;
        for (int i = -1; i <= 1; i++) put(level, at.relative(face.getOpposite(), 2).relative(side, i), Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, shape));
        put(level, at.relative(side.getOpposite(), 2), Blocks.BARREL.defaultBlockState());
        put(level, at.relative(side.getOpposite(), 2).relative(face), Blocks.CRAFTING_TABLE.defaultBlockState());
        put(level, at.relative(side, 1).relative(face, 1), Blocks.BROWN_CARPET.defaultBlockState());
        put(level, at.relative(side, 2).relative(face, 0), Blocks.BROWN_CARPET.defaultBlockState());
        // an old fire, out (a lit one hurts to step on)
        put(level, at.relative(face, 2), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) if (RANDOM.nextInt(3) == 0) floor(level, at.offset(dx, -1, dz), Blocks.PACKED_MUD.defaultBlockState());
        }
    }

    /** Crystal Grotto: amethyst floor with crystals round the edge, gem ore set into the nearby walls. */
    private static void grotto(ServerLevel level, BlockPos at) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos f = at.offset(dx, -1, dz);
                floor(level, f, (dx + dz & 1) == 0 ? Blocks.AMETHYST_BLOCK.defaultBlockState() : Blocks.CALCITE.defaultBlockState());
                boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                if (edge && RANDOM.nextInt(2) == 0) {
                    put(level, f.above(), (RANDOM.nextBoolean() ? Blocks.AMETHYST_CLUSTER : Blocks.LARGE_AMETHYST_BUD).defaultBlockState()
                            .setValue(AmethystClusterBlock.FACING, Direction.UP));
                }
            }
        }
        // gem ore in the walls: the walls of this cave, within 5 blocks, a few of them
        boolean deep = at.getY() < 0;
        List<BlockPos> walls = new ArrayList<>();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -1; dy <= 4; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    BlockPos w = at.offset(dx, dy, dz);
                    BlockState st = level.getBlockState(w);
                    if (!(st.is(Blocks.STONE) || st.is(Blocks.DEEPSLATE) || st.is(Blocks.TUFF) || st.is(Blocks.ANDESITE) || st.is(Blocks.GRANITE)
                            || st.is(Blocks.DIORITE))) continue;
                    for (Direction d : Direction.values()) {
                        if (level.getBlockState(w.relative(d)).isAir()) {
                            walls.add(w);
                            break;
                        }
                    }
                }
            }
        }
        java.util.Collections.shuffle(walls, RANDOM);
        String gem = MiningSettings.GEMS.get(RANDOM.nextInt(MiningSettings.GEMS.size()));
        var ore = MiningContent.ORES.get((deep ? "deepslate_" : "") + gem + "_ore");
        int n = Math.min(walls.size(), 3 + RANDOM.nextInt(3));
        for (int i = 0; i < n && ore != null; i++) level.setBlock(walls.get(i), ore.get().defaultBlockState(), Block.UPDATE_ALL);
        // and a soft glow over the cache
        BlockPos roof = at.above(3);
        if (level.getBlockState(roof).isAir() && level.getBlockState(roof.above()).isSolidRender(level, roof.above())) {
            put(level, roof, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.DOWN));
        }
    }

    /** Puts a block on open air that has a solid floor (never over a wall or into another find). */
    private static void put(ServerLevel level, BlockPos p, BlockState st) {
        if (!level.getBlockState(p).isAir()) return;
        BlockPos below = p.below();
        BlockState b = level.getBlockState(below);
        if (!b.isFaceSturdy(level, below, Direction.UP) && !b.is(Blocks.SPRUCE_FENCE) && !b.is(Blocks.COBBLESTONE_WALL)
                && !(st.getBlock() instanceof AmethystClusterBlock)) return;
        level.setBlock(p, st, Block.UPDATE_ALL);
    }

    /** Swaps a natural floor block (stone-like or dirt) for {@code st}; leaves ores and anything placed alone. */
    private static void floor(ServerLevel level, BlockPos p, BlockState st) {
        BlockState b = level.getBlockState(p);
        if (!b.isSolidRender(level, p) || !level.getBlockState(p.above()).isAir() && !level.getBlockState(p.above()).is(WildBlocks.WILD_CACHE.get())) return;
        if (b.is(Blocks.STONE) || b.is(Blocks.DEEPSLATE) || b.is(Blocks.TUFF) || b.is(Blocks.ANDESITE) || b.is(Blocks.GRANITE) || b.is(Blocks.DIORITE)
                || b.is(Blocks.DIRT) || b.is(Blocks.GRAVEL) || b.is(Blocks.COBBLED_DEEPSLATE) || b.is(Blocks.CALCITE)) {
            level.setBlock(p, st, Block.UPDATE_ALL);
        }
    }

    // ------------------------------------------------------------ admin

    /** /kingdom admin wild place &lt;find&gt;: builds it in the cave near an operator (who must be underground). */
    static Component adminPlace(ServerPlayer p, Site site) {
        ServerLevel level = p.serverLevel();
        Layer layer = Depths.layerAt(level, p.blockPosition());
        if (layer == Layer.SURFACE) return Chat.error(site.name() + " is built underground: go into a cave first.");
        BlockPos at = spot(level, p, layer, size(site), false);
        if (at == null) return Chat.error("No flat cave floor near you big enough for a " + site.name() + ".");
        build(level, site, at, p.getDirection().getOpposite());
        return Chat.info("CAVE_FIND " + site.id() + " " + at.getX() + " " + at.getY() + " " + at.getZ() + ": built a " + site.name() + ".");
    }

    // ------------------------------------------------------------ saved

    /** Squares already done (built, empty, or given up on). Saved as data/kingdom_core_cave_finds.dat. */
    static final class Done extends SavedData {
        private static final String FILE = KingdomCore.MODID + "_cave_finds";
        private final Set<Long> keys = new HashSet<>();

        static Done get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Done::new, Done::load, null), FILE);
        }

        boolean has(long key) {
            return keys.contains(key);
        }

        void add(long key) {
            if (keys.add(key)) setDirty();
        }

        void remove(long key) {
            if (keys.remove(key)) setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.put("done", new LongArrayTag(keys.stream().mapToLong(Long::longValue).toArray()));
            return tag;
        }

        private static Done load(CompoundTag tag, HolderLookup.Provider registries) {
            Done d = new Done();
            for (long k : tag.getLongArray("done")) d.keys.add(k);
            return d;
        }
    }

    // ------------------------------------------------------------ boot check

    /**
     * Boot self test: the pick is stable and every layer can hold a find; under town never gets one; each find builds
     * in a carved room deep under tier 2 land with one cache that names it, guards where it should, and the spot
     * search finds a room. "OK ..." or "FAIL [...]".
     */
    public static String worldTest(ServerLevel level, BlockPos center) {
        List<String> bad = new ArrayList<>();
        WildSettings s = WildSites.settings();
        long seed = level.getSeed();
        Map<String, Integer> seen = new HashMap<>();
        for (Layer l : Layer.values()) {
            if (l == Layer.SURFACE) continue;
            int found = 0;
            for (int i = 0; i < 400; i++) {
                long k = key(i * CELL, (i * 7) * CELL, l);
                Site a = pick(s, k, seed, l), b = pick(s, k, seed, l);
                if (a != b) bad.add("pick isn't stable");
                if (a != null) {
                    found++;
                    seen.merge(a.id(), 1, Integer::sum);
                }
            }
            if (found < 120 || found > 320) bad.add(l.id + ": " + found + "/400 squares have a find");
        }
        for (Site site : s.underground()) if (!seen.containsKey(site.id())) bad.add(site.id() + " is never picked");
        if (key(0, 0, Layer.HOLLOWS) == key(0, 0, Layer.DEEPROCK) || key(0, 0, Layer.HOLLOWS) == key(CELL, 0, Layer.HOLLOWS)
                || key(-1, 0, Layer.HOLLOWS) == key(0, 0, Layer.HOLLOWS)) bad.add("square keys collide");

        // build each find in a carved room deep under tier 2 land
        BlockPos base = center.offset(760, 0, 0);
        int i = 0;
        for (Site site : s.underground()) {
            BlockPos at = new BlockPos(base.getX() + i++ * 24, -40, base.getZ());
            level.getChunk(at); // loads it
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    for (int dy = -2; dy <= 5; dy++) {
                        BlockPos b = at.offset(dx, dy, dz);
                        boolean shell = Math.abs(dx) == 6 || Math.abs(dz) == 6 || dy == -2 || dy == -1 || dy == 5;
                        level.setBlock(b, shell ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
            if (!fits(level, at, size(site))) bad.add(site.id() + ": carved room doesn't fit");
            if (Depths.layerAt(level, at) != Layer.ABYSS) bad.add(site.id() + ": test room isn't in the Abyss (" + Depths.layerAt(level, at) + ")");
            WildCacheBlockEntity be = build(level, site, at, Direction.NORTH);
            if (be == null || !site.id().equals(be.site())) bad.add(site.id() + ": no cache built");
            long caches = WildSites.cachesNear(level, at, 8).stream().filter(c -> c.site().equals(site.id())).count();
            if (caches != 1) bad.add(site.id() + ": " + caches + " caches");
            if (site.guarded()) {
                if (site.guardsAt(1).isEmpty()) bad.add(site.id() + ": no tier 1 guards");
                BlockPos g = WildSites.guardSpot(level, at);
                if (Math.abs(g.getY() - at.getY()) > 6) bad.add(site.id() + ": guard spot " + g.toShortString() + " isn't in the cave");
            }
            if (site.id().equals("crystal_grotto")) {
                int ores = 0;
                for (BlockPos b : BlockPos.betweenClosed(at.offset(-6, -2, -6), at.offset(6, 5, 6))) {
                    if (MiningContent.ORES.values().stream().anyMatch(o -> level.getBlockState(b).is(o.get()))) ores++;
                }
                if (ores < 3) bad.add("crystal_grotto: " + ores + " gem ores in the walls");
            }
            if (site.id().equals("miner_camp")) {
                int lanterns = 0;
                for (BlockPos b : BlockPos.betweenClosed(at.offset(-3, 0, -3), at.offset(3, 3, 3))) if (level.getBlockState(b).is(Blocks.LANTERN)) lanterns++;
                if (lanterns < 2) bad.add("miner_camp: " + lanterns + " lanterns");
            }
        }
        BlockPos town = EnemySpawns.center(level.getServer());
        if (EnemySpawns.ringTierAt(level.getServer(), town) >= 1) bad.add("town " + town.toShortString() + " isn't ring 0");
        return bad.isEmpty() ? "OK " + s.underground().size() + " underground finds, picks " + seen : "FAIL " + bad;
    }
}
