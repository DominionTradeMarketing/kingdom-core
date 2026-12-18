package com.dominiontrademarketing.kingdomcore.world;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Biome names for Xaero's world map. Reads the overworld's biomes straight from the world generator (no chunks are
 * made) in a square around town, finds each connected area of one biome, and gives every big enough area one label at
 * its most inland point, like the region names on a fantasy map (references: Antique Atlas's parchment maps, the
 * named regions of Traveler's Titles). Also sends a coarse grid so the map can name the biome under the mouse.
 *
 * Sent once per login as the "biome_regions" client message; the client draws it (client/map/BiomeLabels).
 * Person 2026-12-18: "Make it so that biomes are labelled on the map".
 */
public final class BiomeRegions {
    /** Square around town that gets names, and one sample per STEP blocks. */
    public static final int RADIUS = 6144, STEP = 32;
    /** The hover grid is every GRID_EVERY-th sample (64 blocks). */
    public static final int GRID_EVERY = 2;
    /** Smallest area that gets a name: 48 samples = about 49,000 square blocks (a 220-block square). */
    public static final int MIN_CELLS = 48;

    @Nullable private static volatile String json;
    private static volatile int[] center;
    private static volatile boolean working;

    private BiomeRegions() {}

    public static void register(IEventBus bus) {
        bus.addListener((ServerStartedEvent e) -> start(e.getServer()));
        bus.addListener((ServerStoppedEvent e) -> {
            json = null;
            center = null;
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                int[] c = BossGates.townCenter(p.server);
                // the town moved (placed after start): work the names out again around it
                if (center != null && Math.hypot(c[0] - center[0], c[1] - center[1]) > 1000) start(p.server);
                send(p);
            }
        });
    }

    /** The message for clients, or null while it's being worked out. */
    @Nullable
    public static String json() {
        return json;
    }

    private static void send(ServerPlayer p) {
        String j = json;
        if (j != null) KingdomPayloads.send(p, new KingdomPayloads.OpenScreen("biome_regions", j));
    }

    /** Works the names out on a background thread (a few seconds), then sends them to everyone online. */
    public static synchronized void start(MinecraftServer server) {
        if (working) return;
        working = true;
        int[] c = BossGates.townCenter(server);
        Thread t = new Thread(() -> {
            try {
                long t0 = System.currentTimeMillis();
                String j = build(server, c[0], c[1]).toString();
                json = j;
                center = c;
                KingdomCore.LOGGER.info("Biome names for the map: {} bytes in {} ms", j.length(), System.currentTimeMillis() - t0);
                server.execute(() -> server.getPlayerList().getPlayers().forEach(BiomeRegions::send));
            } catch (Exception ex) {
                KingdomCore.LOGGER.error("Couldn't work out biome names for the map", ex);
            } finally {
                working = false;
            }
        }, "kingdom_core biome names");
        t.setDaemon(true);
        t.start();
    }

    /** One area of one biome. */
    record Region(int biome, int cells, int labelRow, int labelCol) {}

    public static JsonObject build(MinecraftServer server, int cx, int cz) {
        ServerLevel level = server.overworld();
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        int n = 2 * RADIUS / STEP;
        int qy = QuartPos.fromBlock(256); // high up: always the surface biome
        int x0 = cx - RADIUS, z0 = cz - RADIUS;
        @SuppressWarnings("unchecked")
        Holder<Biome>[] cells = new Holder[n * n];
        IntStream.range(0, n).parallel().forEach(row -> {
            for (int col = 0; col < n; col++) {
                cells[row * n + col] = source.getNoiseBiome(QuartPos.fromBlock(x0 + col * STEP + STEP / 2), qy,
                        QuartPos.fromBlock(z0 + row * STEP + STEP / 2), sampler);
            }
        });
        Map<Holder<Biome>, Integer> index = new HashMap<>();
        List<Holder<Biome>> biomes = new ArrayList<>();
        int[] grid = new int[n * n];
        for (int i = 0; i < cells.length; i++) {
            grid[i] = index.computeIfAbsent(cells[i], b -> {
                biomes.add(b);
                return biomes.size() - 1;
            });
        }
        List<Region> regions = regions(grid, n, i -> labelled(biomes.get(i)));

        JsonObject o = new JsonObject();
        o.addProperty("x0", x0);
        o.addProperty("z0", z0);
        o.addProperty("step", STEP);
        o.addProperty("size", n);
        JsonArray ids = new JsonArray();
        for (Holder<Biome> b : biomes) ids.add(b.unwrapKey().map(k -> k.location().toString()).orElse("minecraft:plains"));
        o.add("biomes", ids);
        JsonArray labels = new JsonArray();
        for (Region r : regions) {
            JsonArray l = new JsonArray();
            l.add(r.biome());
            l.add(x0 + r.labelCol() * STEP + STEP / 2);
            l.add(z0 + r.labelRow() * STEP + STEP / 2);
            l.add(r.cells() * STEP * STEP); // area in square blocks
            labels.add(l);
        }
        o.add("labels", labels);
        // hover grid: every GRID_EVERY-th sample, run-length coded "biome:count" pairs, row by row
        int g = n / GRID_EVERY;
        StringBuilder rle = new StringBuilder();
        int last = -1, run = 0;
        for (int row = 0; row < g; row++) {
            for (int col = 0; col < g; col++) {
                int v = grid[(row * GRID_EVERY) * n + col * GRID_EVERY];
                if (v == last) {
                    run++;
                } else {
                    if (run > 0) rle.append(Integer.toString(last, 36)).append(':').append(Integer.toString(run, 36)).append(',');
                    last = v;
                    run = 1;
                }
            }
        }
        if (run > 0) rle.append(Integer.toString(last, 36)).append(':').append(Integer.toString(run, 36));
        o.addProperty("grid_step", STEP * GRID_EVERY);
        o.addProperty("grid_size", g);
        o.addProperty("grid", rle.toString());
        return o;
    }

    /** Rivers and beaches are thin strips: they'd only clutter the map with names. */
    private static boolean labelled(Holder<Biome> b) {
        return !b.is(BiomeTags.IS_RIVER) && !b.is(BiomeTags.IS_BEACH);
    }

    /**
     * Connected areas (4 neighbours) of one biome with at least MIN_CELLS cells, each with its label spot: the cell
     * furthest from the area's edge, so the name sits inside it rather than on a thin arm. Pure, for tests.
     */
    static List<Region> regions(int[] grid, int n, java.util.function.IntPredicate labelled) {
        // distance (in cells) from each cell to the nearest cell of another biome or the edge of the square
        int[] dist = new int[n * n];
        java.util.Arrays.fill(dist, Integer.MAX_VALUE);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) {
                int i = r * n + c, v = grid[i];
                boolean edge = r == 0 || c == 0 || r == n - 1 || c == n - 1
                        || grid[i - 1] != v || grid[i + 1] != v || grid[i - n] != v || grid[i + n] != v;
                if (edge) {
                    dist[i] = 0;
                    q.add(i);
                }
            }
        }
        while (!q.isEmpty()) {
            int i = q.poll(), r = i / n, c = i % n;
            int[] next = {c > 0 ? i - 1 : -1, c < n - 1 ? i + 1 : -1, r > 0 ? i - n : -1, r < n - 1 ? i + n : -1};
            for (int j : next) {
                if (j >= 0 && dist[j] > dist[i] + 1) {
                    dist[j] = dist[i] + 1;
                    q.add(j);
                }
            }
        }
        boolean[] seen = new boolean[n * n];
        List<Region> out = new ArrayList<>();
        for (int start = 0; start < n * n; start++) {
            if (seen[start]) continue;
            int v = grid[start], cells = 0, best = start;
            q.add(start);
            seen[start] = true;
            while (!q.isEmpty()) {
                int i = q.poll(), r = i / n, c = i % n;
                cells++;
                if (dist[i] > dist[best]) best = i;
                int[] next = {c > 0 ? i - 1 : -1, c < n - 1 ? i + 1 : -1, r > 0 ? i - n : -1, r < n - 1 ? i + n : -1};
                for (int j : next) {
                    if (j >= 0 && !seen[j] && grid[j] == v) {
                        seen[j] = true;
                        q.add(j);
                    }
                }
            }
            if (cells >= MIN_CELLS && labelled.test(v)) out.add(new Region(v, cells, best / n, best % n));
        }
        // biggest first, so the client keeps the big names when space runs out
        out.sort((a, b) -> Integer.compare(b.cells(), a.cells()));
        return out;
    }
}
