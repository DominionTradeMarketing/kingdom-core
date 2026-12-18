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
        return check(server, origin, true);
    }

    /** Checks a town at origin; with place=false it checks a town that is already built (e.g. by TownBuilder). */
    public static String check(MinecraftServer server, BlockPos origin, boolean place) {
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
        if (place) {
            // The world is new each run: high land (Tectonic peaks) can reach into the box. Empty it first so the
            // result doesn't depend on the seed.
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            int cleared = 0;
            for (int x = 0; x < meta.sizeX(); x++) {
                for (int z = 0; z < meta.sizeZ(); z++) {
                    int top = Math.min(level.getMaxBuildHeight() - 1, origin.getY() + meta.height() + 8);
                    for (int y = origin.getY(); y <= top; y++) {
                        m.set(origin.getX() + x, y, origin.getZ() + z);
                        if (!level.getBlockState(m).isAir()) {
                            level.setBlock(m, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                            cleared++;
                        }
                    }
                }
            }
            KingdomCore.LOGGER.info("TOWN_CHECK cleared {} world blocks from the test box first", cleared);
        }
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
            if (place && !TownBuilder.placeTile(level, meta, t, origin)) return "FAIL place " + t.name();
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
            } else if (!got.isAir() && !survives(level, at, got)) {
                cantSurvive.merge(key, 1, Integer::sum);
                example.putIfAbsent("survive " + key, rel.toShortString());
            }
        }
        report("bad state", badState);
        report("changed", changed);
        report("can't survive", cantSurvive);
        report("ok (only connections or water changed)", cosmetic);
        example.forEach((k, v) -> KingdomCore.LOGGER.info("TOWN_CHECK example {} at {}", k, v));
        int problems = 0;
        problems += badState.values().stream().mapToInt(Integer::intValue).sum()
                + changed.values().stream().mapToInt(Integer::intValue).sum()
                + cantSurvive.values().stream().mapToInt(Integer::intValue).sum();
        // every townsperson, guard and animal needs room for its body where it spawns
        List<String> cramped = new ArrayList<>();
        for (TownBuilder.MobSpot m : meta.mobs()) {
            var type = net.minecraft.world.entity.EntityType.byString(m.type());
            if (type.isEmpty()) continue;
            var e = type.get().create(level);
            if (e == null) continue;
            BlockPos p = origin.offset(m.pos());
            e.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
            if (!level.noCollision(e)) cramped.add(m.type().replace("minecraft:", "") + "@" + m.pos().toShortString());
        }
        KingdomCore.LOGGER.info("TOWN_CHECK mobs without room: {}", cramped);
        problems += cramped.size();
        String walk = TownWalk.run(level, meta, origin);
        KingdomCore.LOGGER.info("TOWN_CHECK walk: {}", walk);
        if (!walk.startsWith("OK")) problems++;
        return (problems == 0 ? "OK" : "FAIL") + " walk=" + walk.split(" ")[0] + " blocks=" + total + " badStates=" + badState.size()
                + " changed=" + changed.size() + " cantSurvive=" + cantSurvive.size() + " problems=" + problems;
    }

    /**
     * The land just outside the walls must meet the town's ground: within 3 blocks of the town's edge,
     * the top of the land is at most 3 blocks above or below the town's ground.
     */
    public static String edges(ServerLevel level, TownBuilder.Meta meta, BlockPos origin) {
        int ground = origin.getY() + meta.groundY();
        int bad = 0, n = 0;
        String example = "";
        int x0 = origin.getX(), z0 = origin.getZ(), x1 = x0 + meta.sizeX() - 1, z1 = z0 + meta.sizeZ() - 1;
        for (int x = x0 - 3; x <= x1 + 3; x++) {
            for (int z = z0 - 3; z <= z1 + 3; z++) {
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1) continue;
                n++;
                if (OutskirtsBuilder.POSTS.contains(BlockPos.asLong(x, 0, z))) continue;   // a signpost by the gate
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                if (Math.abs(top - ground) > 3) {
                    bad++;
                    if (example.isEmpty()) example = " e.g. " + x + "," + z + " top=" + top + " ground=" + ground
                            + " block=" + level.getBlockState(new BlockPos(x, top, z)).getBlock().getDescriptionId()
                            + " under=" + level.getBlockState(new BlockPos(x, top - 1, z)).getBlock().getDescriptionId();
                }
            }
        }
        // nothing left hanging in the air: tree tops whose trunks were cut away (play test: floating jungle canopy)
        java.util.List<String> floating = new java.util.ArrayList<>();
        int trees = TownLand.floatingTrees(level, x0 - TownBuilder.BLEND - 8, z0 - TownBuilder.BLEND - 8,
                x1 + TownBuilder.BLEND + 8, z1 + TownBuilder.BLEND + 8, TownBuilder.footprint(meta, origin), false, floating);
        // the slope outside the walls: how many neighbouring columns differ by more than 2 (cliffs)
        int cliffs = 0, cols = 0;
        for (int x = x0 - TownBuilder.BLEND; x <= x1 + TownBuilder.BLEND; x += 2) {
            for (int z = z0 - TownBuilder.BLEND; z <= z1 + TownBuilder.BLEND; z += 2) {
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1) continue;
                int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                int hx = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + 1, z);
                int hz = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z + 1);
                cols++;
                if (Math.abs(h - hx) > 2 || Math.abs(h - hz) > 2) cliffs++;
            }
        }
        // lone pillars or pits left in the slope (play test 2026-12-17: a dirt pillar by the north wall)
        int bumps = 0;
        String bumpExample = "";
        for (int x = x0 - TownBuilder.BLEND; x <= x1 + TownBuilder.BLEND; x++) {
            for (int z = z0 - TownBuilder.BLEND; z <= z1 + TownBuilder.BLEND; z++) {
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1) {
                    z = z1;
                    continue;
                }
                if (OutskirtsBuilder.POSTS.contains(BlockPos.asLong(x, 0, z))) continue;   // lamp posts and signposts
                int top = TownBuilder.naturalTop(level, x, z);
                int fit = TownBuilder.bumpFit(level, x, z, top);
                if (fit != top) {
                    bumps++;
                    if (bumpExample.isEmpty()) bumpExample = " e.g. " + x + "," + z + " top=" + top + " fits=" + fit;
                }
            }
        }
        if (trees > 0) bad++;
        int off = bad - (trees > 0 ? 1 : 0);
        if (bumps > 0) bad++;
        return (bad == 0 ? "OK" : "FAIL") + " columns=" + n + " off=" + off + example
                + " floatingTrees=" + trees + (floating.isEmpty() ? "" : " e.g. " + floating)
                + " slopeCliffs=" + cliffs + "/" + cols + " pillarsOrPits=" + bumps + bumpExample;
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

    /**
     * Whether a block can stay where it is. Crops also need light, and right after a build the light
     * isn't worked out yet (it is a moment later), so for them only the farmland under them counts.
     */
    private static boolean survives(net.minecraft.server.level.ServerLevel level, BlockPos at, net.minecraft.world.level.block.state.BlockState s) {
        if (s.getBlock() instanceof net.minecraft.world.level.block.CropBlock) {
            return level.getBlockState(at.below()).is(net.minecraft.world.level.block.Blocks.FARMLAND);
        }
        return s.canSurvive(level, at);
    }
}
