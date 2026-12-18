package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.GateSites;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Boss gate sites in the overworld. {@code /kingdom admin gates build} finds a spot for every dungeon's gate
 * (at its gate_distance and gate_bearing from town, on dry, fairly flat land, in its gate_biome when one is near),
 * builds a themed shrine there and saves the gate. The Dungeon Scout, the bestiary and land protection all read
 * the saved gates. The site search runs in the background; one shrine is built at a time.
 */
public final class BossGates {
    /** How far from the aimed-for point a site may move to find land or the right biome. */
    private static final int SEARCH_RADIUS = 480;
    private static final int GRID = 48;
    /** Gates keep at least this far apart. */
    private static final int MIN_SPACING = 200;
    private static final int TICKS_BETWEEN_SITES = 40;

    private record Job(String dungeonId, @Nullable ServerPlayer requester) {}

    private static final Deque<Job> QUEUE = new ArrayDeque<>();
    /** The site search runs off the main thread (it only reads terrain noise), then the shrine is built on it. */
    @Nullable private static CompletableFuture<BlockPos> search;
    @Nullable private static Job searching;

    private BossGates() {}

    // ------------------------------------------------------------ town

    /** Center of the town: the saved town zone, or world spawn if the town zone isn't set. Returns {x, z}. */
    public static int[] townCenter(MinecraftServer server) {
        Area town = KingdomData.get(server).zones().get("town");
        if (town != null) return new int[] {(town.minX() + town.maxX()) / 2, (town.minZ() + town.maxZ()) / 2};
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        return new int[] {spawn.getX(), spawn.getZ()};
    }

    /** "about 1,200 blocks north-west of town", or empty if the gate isn't in the overworld. */
    public static String describe(MinecraftServer server, GlobalPos gate) {
        if (!gate.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) return "";
        int[] t = townCenter(server);
        return GateSites.describe(t[0], t[1], gate.pos().getX(), gate.pos().getZ());
    }

    // ------------------------------------------------------------ commands

    public static Component list(MinecraftServer server) {
        MutableComponent msg = Component.literal("Boss gates\n").withStyle(ChatFormatting.GOLD);
        Map<String, GlobalPos> gates = KingdomData.get(server).gates();
        for (DungeonDefinition d : ordered()) {
            GlobalPos g = gates.get(d.id());
            msg.append(Chat.info("- " + d.name() + ": " + (g == null ? "not built" : g.pos().getX() + " " + g.pos().getY() + " " + g.pos().getZ()
                    + " (" + describe(server, g) + ")") + "\n"));
        }
        if (!QUEUE.isEmpty()) msg.append(Chat.info(QUEUE.size() + " still being built."));
        return msg;
    }

    /**
     * When the server starts on a world that already has its gates (the town and first gates were set up), any new
     * boss added since (the Act 2 bosses past the Snow Queen) gets its gate built on its own: nobody has to run
     * /kingdom admin gates build after an update. A fresh world with no gates is left alone.
     */
    public static void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        if (KingdomData.get(server).gates().isEmpty()) return;
        long missing = Definitions.dungeons().values().stream()
                .filter(d -> d.gateDistance() > 0 && !KingdomData.get(server).gates().containsKey(d.id())).count();
        if (missing == 0) return;
        KingdomCore.LOGGER.info("Boss gates: {} new boss(es) without a gate; {}", missing, buildMissing(server, null).getString());
    }

    /** Queues a gate for every dungeon that doesn't have one yet. */
    public static Component buildMissing(MinecraftServer server, @Nullable ServerPlayer requester) {
        Map<String, GlobalPos> gates = KingdomData.get(server).gates();
        int queued = 0;
        for (DungeonDefinition d : ordered()) {
            if (gates.containsKey(d.id()) || d.gateDistance() <= 0 || queued(d.id())) continue;
            QUEUE.add(new Job(d.id(), requester));
            queued++;
        }
        if (queued == 0) return Chat.info("Every boss already has a gate. Use /kingdom admin gates rebuild <boss> to move one.");
        return Chat.info("Building " + queued + " boss gate" + (queued == 1 ? "" : "s") + ". Each takes a few seconds to find a spot; you get a message as each one is done.");
    }

    /** Forgets a gate and finds it a new site. The old shrine stays where it was. */
    public static Component rebuild(MinecraftServer server, String dungeonId, @Nullable ServerPlayer requester) {
        DungeonDefinition d = Definitions.dungeon(dungeonId);
        if (d == null) return Chat.error("No dungeon called " + dungeonId + ".");
        if (d.gateDistance() <= 0) return Chat.error(d.name() + " has no gate_distance in its dungeon file.");
        KingdomData data = KingdomData.get(server);
        data.gates().remove(d.id());
        data.setDirty();
        if (!queued(d.id())) QUEUE.add(new Job(d.id(), requester));
        return Chat.info("Finding a new site for the " + d.name() + " gate. The old shrine stays; break it with /kingdom admin protect bypass if you like.");
    }

    /** Builds a gate shrine right where the player stands and saves the gate there. */
    public static Component buildHere(ServerPlayer player, String dungeonId) {
        DungeonDefinition d = Definitions.dungeon(dungeonId);
        if (d == null) return Chat.error("No dungeon called " + dungeonId + ".");
        ServerLevel level = player.serverLevel();
        BlockPos at = player.blockPosition();
        BlockPos gate = GateBuilder.build(level, at.getX(), at.getY() - 1, at.getZ(), d.theme(), townDirection(level.getServer(), at));
        save(level.getServer(), d, GlobalPos.of(level.dimension(), gate));
        return Component.literal(d.name() + " gate built here.").withStyle(ChatFormatting.GREEN);
    }

    /** Rebuilds a gate's shrine in its current look, where the gate already is (after the shrine design changes). */
    public static Component restyle(MinecraftServer server, String dungeonId) {
        DungeonDefinition d = Definitions.dungeon(dungeonId);
        if (d == null) return Chat.error("No dungeon called " + dungeonId + ".");
        GlobalPos g = KingdomData.get(server).gates().get(d.id());
        if (g == null) return Chat.error(d.name() + " has no gate yet. Use /kingdom admin gates build.");
        ServerLevel level = server.getLevel(g.dimension());
        if (level == null) return Chat.error("That gate's dimension isn't loaded.");
        BlockPos p = g.pos();
        for (int cx = (p.getX() - 24) >> 4; cx <= (p.getX() + 24) >> 4; cx++) {
            for (int cz = (p.getZ() - 24) >> 4; cz <= (p.getZ() + 24) >> 4; cz++) level.getChunk(cx, cz);
        }
        BlockPos gate = GateBuilder.build(level, p.getX(), p.getY() - 1, p.getZ(), d.theme(), townDirection(server, p));
        save(server, d, GlobalPos.of(level.dimension(), gate));
        return Component.literal(d.name() + " gate shrine rebuilt at " + gate.getX() + " " + gate.getY() + " " + gate.getZ() + ".").withStyle(ChatFormatting.GREEN);
    }

    private static boolean queued(String id) {
        return QUEUE.stream().anyMatch(j -> j.dungeonId().equals(id));
    }

    private static List<DungeonDefinition> ordered() {
        List<DungeonDefinition> out = new ArrayList<>(Definitions.dungeons().values());
        out.sort(Comparator.comparingInt(DungeonDefinition::tier).thenComparing(DungeonDefinition::id));
        return out;
    }

    // ------------------------------------------------------------ ticking

    public static void reset() {
        QUEUE.clear();
        if (search != null) search.cancel(true);
        search = null;
        searching = null;
    }


    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        if (search == null) {
            if (QUEUE.isEmpty() || server.getTickCount() % TICKS_BETWEEN_SITES != 0) return;
            Job job = QUEUE.poll();
            DungeonDefinition d = Definitions.dungeon(job.dungeonId());
            if (d == null) return;
            // Read everything the search needs here, on the main thread.
            ServerLevel level = server.overworld();
            int[] town = townCenter(server);
            List<BlockPos> others = otherGates(server, d);
            Area townArea = KingdomData.get(server).zones().get("town");
            searching = job;
            search = CompletableFuture.supplyAsync(() -> findSite(level, d, town[0], town[1], others, townArea), Util.backgroundExecutor());
            return;
        }
        if (!search.isDone()) return;
        Job job = searching;
        CompletableFuture<BlockPos> done = search;
        search = null;
        searching = null;
        DungeonDefinition d = Definitions.dungeon(job.dungeonId());
        if (d == null) return;
        Component result;
        try {
            result = buildAt(server, d, done.join());
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Building the {} gate failed", d.id(), e);
            result = Chat.error("Building the " + d.name() + " gate failed: " + e.getMessage());
        }
        KingdomCore.LOGGER.info("Boss gates: {}", result.getString());
        if (job.requester() != null && !job.requester().hasDisconnected()) job.requester().sendSystemMessage(result);
        if (QUEUE.isEmpty() && job.requester() != null && !job.requester().hasDisconnected()) {
            job.requester().sendSystemMessage(Chat.info("All boss gates done. See them with /kingdom admin gates."));
        }
    }

    private static List<BlockPos> otherGates(MinecraftServer server, DungeonDefinition d) {
        List<BlockPos> others = new ArrayList<>();
        for (Map.Entry<String, GlobalPos> g : KingdomData.get(server).gates().entrySet()) {
            if (!g.getKey().equals(d.id()) && g.getValue().dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) others.add(g.getValue().pos());
        }
        return others;
    }

    /** Builds the shrine at a found site and saves the gate. Main thread only. */
    private static Component buildAt(MinecraftServer server, DungeonDefinition d, BlockPos site) {
        ServerLevel level = server.overworld();
        int[] town = townCenter(server);
        int x = site.getX();
        int z = site.getZ();
        // Load the chunks for real now, then stand the shrine on the actual ground.
        for (int cx = (x - 12) >> 4; cx <= (x + 12) >> 4; cx++) {
            for (int cz = (z - 12) >> 4; cz <= (z + 12) >> 4; cz++) level.getChunk(cx, cz);
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        // Step down past tree trunks and plants to the real ground.
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, ground, z);
        while (m.getY() > level.getMinBuildHeight() + 1) {
            var s = level.getBlockState(m);
            if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.isAir() || !s.isSolid()) m.move(0, -1, 0);
            else break;
        }
        ground = m.getY();
        BlockPos gate = GateBuilder.build(level, x, ground, z, d.theme(), townDirection(server, site));
        save(server, d, GlobalPos.of(level.dimension(), gate));
        return Component.literal(d.name() + " gate built at " + gate.getX() + " " + gate.getY() + " " + gate.getZ()
                + " (" + GateSites.describe(town[0], town[1], x, z) + ").").withStyle(ChatFormatting.GREEN);
    }

    private static void save(MinecraftServer server, DungeonDefinition d, GlobalPos gate) {
        KingdomData data = KingdomData.get(server);
        data.gates().put(d.id(), gate);
        data.setDirty();
    }

    /** Compass bearing from this spot back to town, so the shrine's archway faces the way players come from. */
    private static double townDirection(MinecraftServer server, BlockPos from) {
        int[] t = townCenter(server);
        return GateSites.bearing(from.getX(), from.getZ(), t[0], t[1]);
    }

    // ------------------------------------------------------------ site search

    private record Candidate(int x, int z, int height, boolean biomeMatch, double fromTarget) {}

    /**
     * Picks a site without generating chunks: works from the world generator's terrain heights and biomes.
     * Prefers dry land in the dungeon's biome, closest to the aimed-for point, then the flattest of those.
     */
    public static BlockPos findSite(ServerLevel level, DungeonDefinition d, int townX, int townZ, List<BlockPos> others, @Nullable Area town) {
        int[] target = GateSites.target(townX, townZ, d.gateDistance(), d.gateBearing());
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState random = level.getChunkSource().randomState();
        int sea = gen.getSeaLevel();
        TagKey<Biome> want = d.gateBiome().isEmpty() ? null
                : TagKey.create(Registries.BIOME, ResourceLocation.parse(d.gateBiome()));

        List<Candidate> dry = new ArrayList<>();
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx += GRID) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz += GRID) {
                double off = Math.hypot(dx, dz);
                if (off > SEARCH_RADIUS) continue;
                int x = target[0] + dx;
                int z = target[1] + dz;
                if (town != null && town.grow(64).contains(Area.OVERWORLD, x, z)) continue;
                if (others.stream().anyMatch(o -> Math.hypot(o.getX() - x, o.getZ() - z) < MIN_SPACING)) continue;
                int floor = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
                if (floor <= sea) continue; // sea, river or a dip under sea level: water here
                Holder<Biome> biome = gen.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(floor), QuartPos.fromBlock(z), random.sampler());
                if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_BEACH)) continue;
                dry.add(new Candidate(x, z, floor, want != null && biome.is(want), off));
            }
        }
        if (dry.isEmpty()) {
            KingdomCore.LOGGER.warn("Boss gate {}: no dry land near {} {}, building at the aimed-for point", d.id(), target[0], target[1]);
            return new BlockPos(target[0], 0, target[1]);
        }
        boolean anyMatch = dry.stream().anyMatch(Candidate::biomeMatch);
        if (want != null && !anyMatch) KingdomCore.LOGGER.info("Boss gate {}: no {} biome near the aimed-for point, using any dry land", d.id(), d.gateBiome());
        // The 24 nearest in the right biome, then the flattest of them (with a small pull toward the aimed-for point).
        List<Candidate> pool = dry.stream().filter(c -> !anyMatch || c.biomeMatch())
                .sorted(Comparator.comparingDouble(Candidate::fromTarget)).limit(24).toList();
        Candidate best = null;
        double bestScore = Double.MAX_VALUE;
        for (Candidate c : pool) {
            int min = c.height();
            int max = c.height();
            boolean wet = gen.getBaseHeight(c.x(), c.z(), Heightmap.Types.WORLD_SURFACE_WG, level, random) > c.height();
            for (int[] o : new int[][] {{9, 0}, {-9, 0}, {0, 9}, {0, -9}}) {
                int h = gen.getBaseHeight(c.x() + o[0], c.z() + o[1], Heightmap.Types.OCEAN_FLOOR_WG, level, random);
                int w = gen.getBaseHeight(c.x() + o[0], c.z() + o[1], Heightmap.Types.WORLD_SURFACE_WG, level, random);
                if (w > h) wet = true;
                min = Math.min(min, h);
                max = Math.max(max, h);
            }
            double score = (max - min) * 10 + c.fromTarget() / 40 + (wet ? 60 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return new BlockPos(best.x(), best.height(), best.z());
    }
}
