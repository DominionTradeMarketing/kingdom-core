package com.dominiontrademarketing.kingdomcore.world;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Biome map of the overworld around town, read straight from the world generator (no chunks are generated,
 * so it's safe on the live server). Writes a grid of biome indexes plus a JSON key; tools/worldgen/biomemap.py
 * turns them into pictures and numbers (how big biome patches are, how many kinds of land are near town).
 *
 * In game or console: /kingdom admin biomemap [radius] [step] writes to world/kingdom_biomemap/.
 * CI: -Dkingdom_core.biomemap=<dir> writes the standard maps once the server has started, then stops it.
 */
public final class BiomeMap {
    public static final String RESULT_PREFIX = "KINGDOM_CORE_BIOMEMAP: ";
    private static volatile boolean running;
    /** Ground heights are sampled on every 3rd biome cell in each direction (48 blocks on the wide map). */
    private static final int HEIGHT_EVERY = 3;

    private BiomeMap() {}

    /** Families used to judge whether the land around town feels varied. First match wins. */
    private static final String[][] FAMILIES = {
            {"ocean", "minecraft:is_ocean"},
            {"river", "minecraft:is_river"},
            {"beach", "minecraft:is_beach"},
            {"mushroom", "c:is_mushroom"},
            {"badlands", "minecraft:is_badlands"},
            {"desert", "c:is_desert"},
            {"savanna", "minecraft:is_savanna"},
            {"jungle", "minecraft:is_jungle"},
            {"swamp", "c:is_swamp"},
            {"snowy", "c:is_snowy"},
            {"mountain", "minecraft:is_mountain"},
            {"taiga", "minecraft:is_taiga"},
            {"forest", "minecraft:is_forest"},
            {"plains", "c:is_plains"},
            {"dry", "c:is_dry"},
            {"wet", "c:is_wet"},
    };

    public static void register(IEventBus bus) {
        String dir = System.getProperty("kingdom_core.biomemap");
        if (dir == null || dir.isBlank()) return;
        bus.addListener((ServerStartedEvent e) -> {
            MinecraftServer server = e.getServer();
            try {
                Path out = Path.of(dir);
                // -Dkingdom_core.biomemap.center=x,z centers the maps there (the live town), else on town or spawn.
                String at = System.getProperty("kingdom_core.biomemap.center", "");
                int[] c = at.matches("-?\\d+,-?\\d+")
                        ? java.util.Arrays.stream(at.split(",")).mapToInt(Integer::parseInt).toArray()
                        : BossGates.townCenter(server);
                write(server, out, "wide", c[0], c[1], 6144, 16, Boolean.getBoolean("kingdom_core.biomemap.heights"));
                write(server, out, "near", c[0], c[1], 2048, 4, false);
                KingdomCore.LOGGER.info("{}PASS wrote {}", RESULT_PREFIX, out.toAbsolutePath());
            } catch (Exception ex) {
                KingdomCore.LOGGER.error("{}FAIL", RESULT_PREFIX, ex);
            }
            server.halt(false);
        });
    }

    /** /kingdom admin biomemap: runs off the main thread so the server keeps ticking. */
    public static Component command(MinecraftServer server, int radius, int step) {
        if (running) return Component.literal("A biome map is already being written.");
        running = true;
        Path out = server.getWorldPath(LevelResource.ROOT).resolve("kingdom_biomemap");
        int[] c = BossGates.townCenter(server);
        Thread t = new Thread(() -> {
            try {
                write(server, out, "map", c[0], c[1], radius, step, false);
                server.execute(() -> server.getPlayerList().broadcastSystemMessage(
                        Component.literal("Biome map written to " + out.toAbsolutePath()), false));
            } catch (Exception ex) {
                KingdomCore.LOGGER.error("Biome map failed", ex);
            } finally {
                running = false;
            }
        }, "kingdom_core biome map");
        t.setDaemon(true);
        t.start();
        return Component.literal("Writing a biome map " + radius + " blocks around town, one sample every " + step
                + " blocks. No chunks are generated.");
    }

    /** Samples a square of side 2*radius around (cx, cz), one biome every {@code step} blocks. */
    public static void write(MinecraftServer server, Path dir, String name, int cx, int cz, int radius, int step, boolean heights) throws IOException {
        ServerLevel level = server.overworld();
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        int size = 2 * radius / step;
        // High above the ground, so every sample is a surface biome and never a cave biome.
        int qy = QuartPos.fromBlock(256);
        Map<Holder<Biome>, Integer> index = new ConcurrentHashMap<>();
        List<Holder<Biome>> order = java.util.Collections.synchronizedList(new ArrayList<>());
        short[] grid = new short[size * size];
        // Optional ground height (ocean floor heightmap from the generator, no chunks made), for picking town sites.
        // It is slow (a whole noise column per sample), so it is sampled every HEIGHT_EVERY cells only.
        int hsize = size / HEIGHT_EVERY;
        short[] height = heights ? new short[hsize * hsize] : null;
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        long start = System.currentTimeMillis();
        IntStream.range(0, size).parallel().forEach(row -> {
            int z = cz - radius + row * step;
            for (int col = 0; col < size; col++) {
                int x = cx - radius + col * step;
                Holder<Biome> b = source.getNoiseBiome(QuartPos.fromBlock(x), qy, QuartPos.fromBlock(z), sampler);
                int i = index.computeIfAbsent(b, k -> {
                    synchronized (order) {
                        order.add(k);
                        return order.size() - 1;
                    }
                });
                grid[row * size + col] = (short) i;
                if (height != null && row % HEIGHT_EVERY == 0 && col % HEIGHT_EVERY == 0 && row / HEIGHT_EVERY < hsize && col / HEIGHT_EVERY < hsize)
                    height[(row / HEIGHT_EVERY) * hsize + col / HEIGHT_EVERY] = (short) gen.getBaseHeight(x, z,
                            net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
            }
        });

        Files.createDirectories(dir);
        ByteBuffer buf = ByteBuffer.allocate(grid.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (short s : grid) buf.putShort(s);
        Files.write(dir.resolve(name + ".bin"), buf.array());
        if (height != null) {
            ByteBuffer hb = ByteBuffer.allocate(height.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (short h : height) hb.putShort(h);
            Files.write(dir.resolve(name + ".height.bin"), hb.array());
        }

        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("seed", level.getSeed());
        json.addProperty("center_x", cx);
        json.addProperty("center_z", cz);
        json.addProperty("radius", radius);
        json.addProperty("step", step);
        json.addProperty("size", size);
        json.addProperty("sea_level", gen.getSeaLevel());
        if (height != null) {
            json.addProperty("height_every", HEIGHT_EVERY);
            json.addProperty("height_size", hsize);
        }
        JsonArray biomes = new JsonArray();
        for (Holder<Biome> b : order) {
            JsonObject o = new JsonObject();
            o.addProperty("id", b.unwrapKey().map(k -> k.location().toString()).orElse("?"));
            o.addProperty("family", family(b));
            JsonArray tags = new JsonArray();
            for (String[] f : FAMILIES) {
                if (b.is(TagKey.create(Registries.BIOME, ResourceLocation.parse(f[1])))) tags.add(f[1]);
            }
            o.add("tags", tags);
            biomes.add(o);
        }
        json.add("biomes", biomes);
        JsonArray gates = new JsonArray();
        Map<String, DungeonDefinition> dungeons = new LinkedHashMap<>(Definitions.dungeons());
        for (DungeonDefinition d : dungeons.values()) {
            if (d.gateDistance() <= 0) continue;
            JsonObject g = new JsonObject();
            g.addProperty("id", d.id());
            g.addProperty("distance", d.gateDistance());
            g.addProperty("bearing", d.gateBearing());
            g.addProperty("biome", d.gateBiome());
            gates.add(g);
        }
        json.add("gates", gates);
        Files.writeString(dir.resolve(name + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(json));
        KingdomCore.LOGGER.info("{}{}: {}x{} samples, {} biomes, {} ms", RESULT_PREFIX, name, size, size, order.size(),
                System.currentTimeMillis() - start);
    }

    private static String family(Holder<Biome> b) {
        for (String[] f : FAMILIES) {
            if (b.is(TagKey.create(Registries.BIOME, ResourceLocation.parse(f[1])))) return f[0];
        }
        return b.is(BiomeTags.IS_OVERWORLD) ? "other" : "none";
    }
}
