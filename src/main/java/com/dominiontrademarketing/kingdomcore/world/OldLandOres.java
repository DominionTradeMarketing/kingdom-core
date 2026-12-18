package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.mining.MiningContent;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Gems, silver and Deepsteel for land explored before the mining update (person 2026-12-18 09:32 UTC: "Where am i
 * supposed to go mining?"). Mining ores only came with world generation, so the caves near town had none. Each old
 * overworld chunk, the first time it loads after this update, gets the same ore veins world generation gives new land
 * (the very same placed features, by biome and height), unless it already has mining ores (made after the update) or
 * lies in town, spawn, a boss gate or kingdom land (built ground). A couple of milliseconds a tick at most, and only
 * once its neighbours are loaded (veins can reach over the edge). Saved on the chunk as {@link WorldGen#ORE_PASS}.
 */
public final class OldLandOres {
    /** Bump to give every chunk another look. */
    public static final int VERSION = 1;
    private static final long BUDGET_NS = 2_000_000L;
    /** The mining ore features, as world generation places them (worldgen/placed_feature/ore_*.json). */
    static final List<String> FEATURES = List.of("ore_silver", "ore_deepsteel", "ore_ruby", "ore_sapphire", "ore_topaz", "ore_jade",
            "ore_onyx", "ore_moonstone");

    private static final Queue<Long> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> QUEUED = ConcurrentHashMap.newKeySet();
    private static final AtomicLong SEEDED = new AtomicLong(), HAD = new AtomicLong(), SKIPPED = new AtomicLong(), NEW = new AtomicLong(),
            ORES = new AtomicLong();

    private OldLandOres() {}

    public static void register(IEventBus bus) {
        bus.addListener(OldLandOres::onLoad);
        bus.addListener(OldLandOres::onTick);
        bus.addListener((ServerStoppingEvent e) -> {
            QUEUE.clear();
            QUEUED.clear();
        });
    }

    private static void onLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (chunk.getData(WorldGen.ORE_PASS.get()) >= VERSION) return;
        if (event.isNewChunk()) {
            mark(chunk); // world generation gave it its ores
            NEW.incrementAndGet();
            return;
        }
        long key = chunk.getPos().toLong();
        if (QUEUED.add(key)) QUEUE.add(key);
    }

    private static void mark(LevelChunk chunk) {
        chunk.setData(WorldGen.ORE_PASS.get(), VERSION);
        chunk.setUnsaved(true);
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
            if (chunk.getData(WorldGen.ORE_PASS.get()) >= VERSION) {
                QUEUED.remove(key);
                continue;
            }
            if (!neighboursLoaded(level, cp)) {
                QUEUE.add(key); // try again later
                continue;
            }
            QUEUED.remove(key);
            if (zones == null) zones = new RavineFill.Zones(server);
            seed(level, chunk, zones);
        }
    }

    private static boolean neighboursLoaded(ServerLevel level, ChunkPos cp) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) if (level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz) == null) return false;
        }
        return true;
    }

    /** Whether this chunk already holds any mining ore (made after the mining update). Reads only section palettes. */
    static boolean hasMiningOre(LevelChunk chunk) {
        List<Block> ores = new ArrayList<>();
        for (var o : MiningContent.ORES.values()) ores.add(o.get());
        for (LevelChunkSection section : chunk.getSections()) {
            if (section.hasOnlyAir()) continue;
            if (section.getStates().maybeHas((BlockState st) -> ores.contains(st.getBlock()))) {
                // the palette may list a block no longer there: look for a real one
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) if (ores.contains(section.getBlockState(x, y, z).getBlock())) return true;
                    }
                }
            }
        }
        return false;
    }

    /** Gives one old chunk its mining ores (or marks it done if it has them, or is built land). Returns ore blocks added. */
    static int seed(ServerLevel level, LevelChunk chunk, RavineFill.Zones zones) {
        ChunkPos cp = chunk.getPos();
        mark(chunk);
        int cx = cp.getMiddleBlockX(), cz = cp.getMiddleBlockZ();
        // any corner or the middle on built land (veins reach a few blocks out: a margin of 4)
        boolean built = zones.protectedAt(cx, cz);
        for (int x : new int[] {cp.getMinBlockX() - 4, cp.getMaxBlockX() + 4}) {
            for (int z : new int[] {cp.getMinBlockZ() - 4, cp.getMaxBlockZ() + 4}) built |= zones.protectedAt(x, z);
        }
        if (built) {
            SKIPPED.incrementAndGet();
            return 0;
        }
        if (hasMiningOre(chunk)) {
            HAD.incrementAndGet();
            return 0;
        }
        int before = count(chunk);
        var registry = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        var gen = level.getChunkSource().getGenerator();
        RandomSource random = RandomSource.create(level.getSeed() ^ cp.toLong() * 0x9E3779B97F4A7C15L ^ 0x6f72655f70617373L);
        BlockPos origin = new BlockPos(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ());
        for (String id : FEATURES) {
            PlacedFeature f = registry.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, id));
            if (f == null) continue;
            try {
                // with the biome check, like world generation: gems only where their biome is
                f.placeWithBiomeCheck(level, gen, random, origin);
            } catch (RuntimeException ex) {
                KingdomCore.LOGGER.warn("Old land ores: {} failed in chunk {}: {}", id, cp, ex.toString());
            }
        }
        // ore features write straight into the chunk's sections: tell players who already see this chunk
        List<Block> ores = new ArrayList<>();
        for (var o : MiningContent.ORES.values()) ores.add(o.get());
        for (int i = 0; i < chunk.getSections().length; i++) {
            LevelChunkSection section = chunk.getSections()[i];
            if (section.hasOnlyAir() || !section.getStates().maybeHas((BlockState st) -> ores.contains(st.getBlock()))) continue;
            int baseY = level.getSectionYFromSectionIndex(i) << 4;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        if (ores.contains(section.getBlockState(x, y, z).getBlock())) {
                            level.getChunkSource().blockChanged(new BlockPos(cp.getMinBlockX() + x, baseY + y, cp.getMinBlockZ() + z));
                        }
                    }
                }
            }
        }
        chunk.setUnsaved(true);
        int added = Math.max(0, count(chunk) - before);
        SEEDED.incrementAndGet();
        ORES.addAndGet(added);
        return added;
    }

    /** Mining ore blocks in a chunk (for the counters and the self test). */
    static int count(LevelChunk chunk) {
        List<Block> ores = new ArrayList<>();
        for (var o : MiningContent.ORES.values()) ores.add(o.get());
        int n = 0;
        for (LevelChunkSection section : chunk.getSections()) {
            if (section.hasOnlyAir() || !section.getStates().maybeHas((BlockState st) -> ores.contains(st.getBlock()))) continue;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) if (ores.contains(section.getBlockState(x, y, z).getBlock())) n++;
                }
            }
        }
        return n;
    }

    /** For /kingdom admin ravines (one status line). */
    public static String status() {
        return "Old land ores: " + SEEDED.get() + " chunks given ores (" + ORES.get() + " ore blocks), " + HAD.get() + " had them, "
                + SKIPPED.get() + " built land, " + NEW.get() + " new, " + QUEUE.size() + " waiting.";
    }

    public static Component statusLine() {
        return Component.literal(status());
    }

    /**
     * Boot self test: strips the mining ores from a stone chunk far out (as if it were old land), runs the pass on it
     * and checks it got ores back, that a second look adds none, and that town ground is left alone. "OK ..." or
     * "FAIL [...]".
     */
    public static String selfTest(ServerLevel level, BlockPos center) {
        List<String> bad = new ArrayList<>();
        MinecraftServer server = level.getServer();
        RavineFill.Zones zones = new RavineFill.Zones(server);
        int got = 0, tried = 0;
        for (int t = 0; t < 8 && got == 0; t++) {
            ChunkPos cp = new ChunkPos((center.getX() >> 4) - 30 - t * 2, (center.getZ() >> 4) + 30);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) level.getChunk(cp.x + dx, cp.z + dz);
            LevelChunk chunk = level.getChunk(cp.x, cp.z);
            if (zones.protectedAt(cp.getMiddleBlockX(), cp.getMiddleBlockZ())) continue;
            tried++;
            // make it "old land": no mining ores, never looked at
            for (BlockPos p : BlockPos.betweenClosed(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(), cp.getMaxBlockX(), 200, cp.getMaxBlockZ())) {
                BlockState st = chunk.getBlockState(p);
                if (MiningContent.ORES.values().stream().anyMatch(o -> st.is(o.get()))) {
                    level.setBlock(p, (p.getY() < 0 ? net.minecraft.world.level.block.Blocks.DEEPSLATE : net.minecraft.world.level.block.Blocks.STONE)
                            .defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            chunk.setData(WorldGen.ORE_PASS.get(), 0);
            if (hasMiningOre(chunk)) bad.add("chunk " + cp + " still has ores after stripping");
            got = seed(level, chunk, zones);
            if (chunk.getData(WorldGen.ORE_PASS.get()) < VERSION) bad.add("chunk " + cp + " not marked done");
            int again = seed(level, chunk, zones);
            if (again != 0) bad.add("a second look added " + again + " more ores");
        }
        if (got == 0) bad.add("no ores added to an old chunk (" + tried + " tried)");
        // town ground stays as it is
        BlockPos town = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.center(server);
        if (!zones.protectedAt(town.getX(), town.getZ())) bad.add("town center isn't protected ground");
        else {
            LevelChunk tc = level.getChunk(town.getX() >> 4, town.getZ() >> 4);
            tc.setData(WorldGen.ORE_PASS.get(), 0);
            int before = count(tc);
            seed(level, tc, zones);
            if (count(tc) != before) bad.add("ores added under town");
        }
        // every entrance built is written down for the Jeweler's "where to dig" pointer
        EntranceBook.tick(server);
        for (CaveEntrances.Entrance e : CaveEntrances.placed()) {
            if (!EntranceBook.all(server).contains(e.outside())) {
                bad.add("entrance at " + e.outside().toShortString() + " not in the entrance book");
                break;
            }
        }
        BlockPos near = EntranceBook.nearest(server, center);
        if (!CaveEntrances.placed().isEmpty() && near == null) bad.add("no nearest entrance though some were built");
        return bad.isEmpty() ? "OK " + got + " ores added to an old chunk, " + EntranceBook.size(server) + " entrances in the book" : "FAIL " + bad;
    }
}
