package com.dominiontrademarketing.kingdomcore.town;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * CI check for the town: places every tile and then looks at every block.
 * Reports block states the game couldn't read as written, blocks that came out different,
 * and blocks that can't survive where they are (they'd pop off as soon as something updates them).
 */
public final class TownCheck {
    private TownCheck() {}

    public static String run(MinecraftServer server, BlockPos origin) {
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (meta == null) return "FAIL no town.json";
        ServerLevel level = server.overworld();
        var blocks = level.holderLookup(Registries.BLOCK);
        Map<String, Integer> badState = new TreeMap<>();
        Map<String, Integer> changed = new TreeMap<>();
        Map<String, Integer> cantSurvive = new TreeMap<>();
        Map<String, String> example = new TreeMap<>();
        Map<String, Integer> cosmetic = new TreeMap<>();
        int total = 0;
        List<Object[]> placed = new ArrayList<>();
        for (TownBuilder.Tile t : meta.tiles()) {
            CompoundTag nbt;
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(TownBuilder.NAMESPACE, "structure/town/" + t.name() + ".nbt");
            try (InputStream in = server.getResourceManager().getResource(id).orElseThrow().open()) {
                nbt = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            } catch (Exception e) {
                return "FAIL read " + t.name() + " " + e;
            }
            ListTag palette = nbt.getList("palette", Tag.TAG_COMPOUND);
            BlockState[] states = new BlockState[palette.size()];
            for (int i = 0; i < palette.size(); i++) {
                CompoundTag p = palette.getCompound(i);
                BlockState s = NbtUtils.readBlockState(blocks, p);
                states[i] = s;
                String written = describe(p);
                String got = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
                boolean ok = p.getString("Name").endsWith(":" + got) || p.getString("Name").equals(got);
                CompoundTag props = p.getCompound("Properties");
                for (String k : props.getAllKeys()) {
                    Property<?> prop = s.getBlock().getStateDefinition().getProperty(k);
                    if (prop == null || !valueName(s, prop).equals(props.getString(k))) ok = false;
                }
                if (!ok) {
                    badState.merge(written, 1, Integer::sum);
                }
            }
            if (!TownBuilder.placeTile(level, meta, t, origin)) return "FAIL place " + t.name();
            ListTag list = nbt.getList("blocks", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag b = list.getCompound(i);
                var pos = b.getList("pos", Tag.TAG_INT);
                BlockPos at = origin.offset(t.x() + pos.getInt(0), pos.getInt(1), t.z() + pos.getInt(2));
                placed.add(new Object[] {at, states[b.getInt("state")]});
            }
            total += list.size();
        }
        for (Object[] p : placed) {
            BlockPos at = (BlockPos) p[0];
            BlockState want = (BlockState) p[1];
            BlockState got = level.getBlockState(at);
            BlockPos rel = at.subtract(origin);
            String key = want.toString().replace("Block{minecraft:", "").replace("}", "");
            if (!got.equals(want) && cosmetic(want, got)) {
                cosmetic.merge(key, 1, Integer::sum);
            } else if (!got.equals(want)) {
                changed.merge(key + " -> " + got.toString().replace("Block{minecraft:", "").replace("}", ""), 1, Integer::sum);
                example.putIfAbsent("changed " + key, rel.toShortString());
            } else if (!got.isAir() && !got.canSurvive(level, at)) {
                cantSurvive.merge(key, 1, Integer::sum);
                example.putIfAbsent("survive " + key, rel.toShortString());
            }
        }
        report("bad state", badState);
        report("changed", changed);
        report("can't survive", cantSurvive);
        report("ok (only connections or water changed)", cosmetic);
        example.forEach((k, v) -> KingdomCore.LOGGER.info("TOWN_CHECK example {} at {}", k, v));
        int problems = badState.values().stream().mapToInt(Integer::intValue).sum()
                + changed.values().stream().mapToInt(Integer::intValue).sum()
                + cantSurvive.values().stream().mapToInt(Integer::intValue).sum();
        String walk = TownWalk.run(level, meta, origin);
        KingdomCore.LOGGER.info("TOWN_CHECK walk: {}", walk);
        if (!walk.startsWith("OK")) problems++;
        return (problems == 0 ? "OK" : "FAIL") + " walk=" + walk.split(" ")[0] + " blocks=" + total + " badStates=" + badState.size()
                + " changed=" + changed.size() + " cantSurvive=" + cantSurvive.size() + " problems=" + problems;
    }

    /** Same block, and only side connections, stair shape or waterlogging differ: the game fixed those up itself. */
    private static boolean cosmetic(BlockState want, BlockState got) {
        if (want.getBlock() != got.getBlock()) return false;
        for (Property<?> p : want.getProperties()) {
            if (want.getValue(p).equals(got.getValue(p))) continue;
            if (!COSMETIC.contains(p.getName())) return false;
        }
        return true;
    }

    private static final java.util.Set<String> COSMETIC = java.util.Set.of("north", "south", "east", "west", "up", "shape", "waterlogged");

    private static <T extends Comparable<T>> String valueName(BlockState s, Property<T> p) {
        return p.getName(s.getValue(p));
    }

    private static String describe(CompoundTag p) {
        StringBuilder sb = new StringBuilder(p.getString("Name"));
        CompoundTag props = p.getCompound("Properties");
        if (!props.isEmpty()) {
            sb.append('[');
            boolean first = true;
            for (String k : props.getAllKeys()) {
                if (!first) sb.append(',');
                sb.append(k).append('=').append(props.getString(k));
                first = false;
            }
            sb.append(']');
        }
        return sb.toString();
    }

    private static void report(String what, Map<String, Integer> counts) {
        counts.forEach((k, v) -> KingdomCore.LOGGER.info("TOWN_CHECK {}: {} x{}", what, k, v));
    }
}
