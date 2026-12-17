package com.dominiontrademarketing.kingdomcore.town;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.BlendShape;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The land around the town: how the slope outside the walls is shaped, how it is dressed to match the wild
 * around it, and the clean-up of tree pieces left hanging in the air. Play test 2026-12-16: a dead-flat grass
 * strip along the wall, then straight dirt terraces into the jungle, and floating chunks of jungle canopy.
 * Built on the advice to avoid straight lines and round things off (minecraft.net landscaping tutorial).
 */
public final class TownLand {
    /** Block update flags: tell clients, keep shapes as they are, never drop anything. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    /** Largest tree group followed when checking whether it stands on the ground. Bigger ones count as standing. */
    private static final int MAX_GROUP = 40_000;

    private TownLand() {}

    static boolean isTreePart(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(Blocks.VINE) || s.is(Blocks.BEE_NEST)
                || s.is(Blocks.COCOA) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS);
    }

    private static boolean isTrunk(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS);
    }

    /** Ground a tree can stand on: a real block that isn't part of a tree (water counts, for mangroves). */
    private static boolean holdsUp(ServerLevel level, BlockPos p, BlockState s) {
        if (s.isAir() || isTreePart(s)) return false;
        if (!s.getFluidState().isEmpty()) return true;
        return !s.canBeReplaced() && s.isCollisionShapeFullBlock(level, p);
    }

    /**
     * Finds groups of logs and leaves (and vines on them) in the columns x0..x1, z0..z1 that don't stand on
     * anything: no trunk on the ground and no leaves resting on the ground. With remove=true they are taken
     * away without drops. Returns how many such groups there were.
     */
    public static int floatingTrees(ServerLevel level, int x0, int z0, int x1, int z1, boolean remove, List<String> examples) {
        return floatingTrees(level, x0, z0, x1, z1, null, remove, examples);
    }

    /**
     * Same, leaving out the columns inside {@code skip} (the town itself: its timber frames and hedges are
     * built, not grown, and must never be taken for a tree).
     */
    public static int floatingTrees(ServerLevel level, int x0, int z0, int x1, int z1,
                                    @javax.annotation.Nullable net.minecraft.world.level.levelgen.structure.BoundingBox skip,
                                    boolean remove, List<String> examples) {
        // blocks already known to belong to a tree that stands: a search that reaches one stops there
        Set<Long> standing = new HashSet<>();
        Set<Long> floating = new HashSet<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int groups = 0, blocks = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (skip != null && x >= skip.minX() && x <= skip.maxX() && z >= skip.minZ() && z <= skip.maxZ()) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                int bottom = Math.max(level.getMinBuildHeight(), top - 64);
                // look down the column from the top through tree blocks and air until real ground
                for (int y = top; y > bottom; y--) {
                    m.set(x, y, z);
                    BlockState s = level.getBlockState(m);
                    if (!s.isAir() && !isTreePart(s) && !s.canBeReplaced()) break;
                    if (!isTreePart(s) || s.is(Blocks.VINE)) continue;
                    long key = m.asLong();
                    if (standing.contains(key) || floating.contains(key)) continue;
                    List<BlockPos> group = new ArrayList<>();
                    boolean stands = follow(level, m.immutable(), standing, group) || reachesInto(group, skip);
                    Set<Long> into = stands ? standing : floating;
                    for (BlockPos p : group) into.add(p.asLong());
                    if (stands) continue;
                    groups++;
                    blocks += group.size();
                    if (examples.size() < 5) {
                        examples.add(group.size() + " blocks at " + group.get(0).toShortString());
                    }
                    if (remove) {
                        for (BlockPos p : group) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                }
            }
        }
        if (groups > 0) {
            KingdomCore.LOGGER.info("TOWN_LAND {} {} floating tree pieces ({} blocks){}", remove ? "removed" : "found",
                    groups, blocks, examples.isEmpty() ? "" : " e.g. " + examples);
        }
        return groups;
    }

    private static boolean reachesInto(List<BlockPos> group, @javax.annotation.Nullable net.minecraft.world.level.levelgen.structure.BoundingBox skip) {
        if (skip == null) return false;
        for (BlockPos p : group) {
            if (p.getX() >= skip.minX() && p.getX() <= skip.maxX() && p.getZ() >= skip.minZ() && p.getZ() <= skip.maxZ()) return true;
        }
        return false;
    }

    /**
     * Follows the tree blocks touching start (corners count), downward first, until it finds ground under a
     * trunk or leaves, or a block already known to stand. Returns true if the group stands. When it returns
     * false, group holds the whole floating piece.
     */
    private static boolean follow(ServerLevel level, BlockPos start, Set<Long> standing, List<BlockPos> group) {
        ArrayDeque<BlockPos> stack = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        stack.push(start);
        seen.add(start.asLong());
        while (!stack.isEmpty()) {
            BlockPos p = stack.pop();
            group.add(p);
            if (group.size() > MAX_GROUP) return true;
            BlockState s = level.getBlockState(p);
            BlockPos below = p.below();
            if ((isTrunk(s) || s.is(BlockTags.LEAVES)) && holdsUp(level, below, level.getBlockState(below))) return true;
            // leaves someone placed (persistent) belong to a build, not a wild tree
            if (s.is(BlockTags.LEAVES) && s.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)
                    && s.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) return true;
            // push upward and sideways first so the blocks below come off the stack first
            for (int dy = 1; dy >= -1; dy--) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos o = p.offset(dx, dy, dz);
                        long k = o.asLong();
                        if (seen.contains(k)) continue;
                        if (standing.contains(k)) return true;
                        if (isTreePart(level.getBlockState(o))) {
                            seen.add(k);
                            stack.push(o);
                        }
                    }
                }
            }
        }
        return false;
    }

    /** What grows in the wild around the town, sampled just outside the blended ring. */
    record Flora(Map<Block, Integer> logs, List<BlockState> plants, double treeCover, double plantCover) {
        Block mainLog() {
            return logs.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        }
    }

    static Flora sample(ServerLevel level, int x0, int z0, int x1, int z1, int from, int to) {
        Map<Block, Integer> logs = new HashMap<>();
        List<BlockState> plants = new ArrayList<>();
        int n = 0, trees = 0, plantCols = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int d = from; d <= to; d += 4) {
            for (int i = x0 - d; i <= x1 + d; i += 3) {
                for (int[] c : new int[][] {{i, z0 - d}, {i, z1 + d}}) {
                    n++;
                    int[] r = sampleColumn(level, m, c[0], c[1], logs, plants);
                    trees += r[0];
                    plantCols += r[1];
                }
            }
            for (int i = z0 - d; i <= z1 + d; i += 3) {
                for (int[] c : new int[][] {{x0 - d, i}, {x1 + d, i}}) {
                    n++;
                    int[] r = sampleColumn(level, m, c[0], c[1], logs, plants);
                    trees += r[0];
                    plantCols += r[1];
                }
            }
        }
        return new Flora(logs, plants, n == 0 ? 0 : (double) trees / n, n == 0 ? 0 : (double) plantCols / n);
    }

    private static int[] sampleColumn(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z,
                                      Map<Block, Integer> logs, List<BlockState> plants) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int tree = 0, plant = 0;
        BlockState t = level.getBlockState(m.set(x, top, z));
        if (t.is(BlockTags.LEAVES) || t.is(BlockTags.LOGS)) {
            tree = 1;
            for (int y = top; y >= Math.max(ground, top - 24); y--) {
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (s.is(BlockTags.LOGS)) {
                    logs.merge(s.getBlock(), 1, Integer::sum);
                    break;
                }
            }
        }
        BlockState above = level.getBlockState(m.set(x, ground + 1, z));
        if (!above.isAir() && above.canBeReplaced() && above.getFluidState().isEmpty()
                && !(above.getBlock() instanceof DoublePlantBlock) && !above.is(Blocks.SNOW)) {
            plant = 1;
            if (plants.size() < 400) plants.add(above.getBlock().defaultBlockState());
        }
        return new int[] {tree, plant};
    }

    static TreeGrower growerFor(Block log) {
        if (log == null) return TreeGrower.OAK;
        if (log == Blocks.SPRUCE_LOG) return TreeGrower.SPRUCE;
        if (log == Blocks.BIRCH_LOG) return TreeGrower.BIRCH;
        if (log == Blocks.JUNGLE_LOG) return TreeGrower.JUNGLE;
        if (log == Blocks.ACACIA_LOG) return TreeGrower.ACACIA;
        if (log == Blocks.DARK_OAK_LOG) return TreeGrower.DARK_OAK;
        if (log == Blocks.CHERRY_LOG) return TreeGrower.CHERRY;
        if (log == Blocks.MANGROVE_LOG) return TreeGrower.MANGROVE;
        return TreeGrower.OAK;
    }

    static BlockState saplingFor(Block log) {
        if (log == Blocks.SPRUCE_LOG) return Blocks.SPRUCE_SAPLING.defaultBlockState();
        if (log == Blocks.BIRCH_LOG) return Blocks.BIRCH_SAPLING.defaultBlockState();
        if (log == Blocks.JUNGLE_LOG) return Blocks.JUNGLE_SAPLING.defaultBlockState();
        if (log == Blocks.ACACIA_LOG) return Blocks.ACACIA_SAPLING.defaultBlockState();
        if (log == Blocks.DARK_OAK_LOG) return Blocks.DARK_OAK_SAPLING.defaultBlockState();
        if (log == Blocks.CHERRY_LOG) return Blocks.CHERRY_SAPLING.defaultBlockState();
        if (log == Blocks.MANGROVE_LOG) return Blocks.MANGROVE_PROPAGULE.defaultBlockState();
        return Blocks.OAK_SAPLING.defaultBlockState();
    }

    /**
     * Plants the reshaped land like the wild around it: the same kind of trees about as thick as outside (not
     * right against the wall), and the same grass, ferns and flowers. Returns a short summary for the log.
     */
    static String dress(ServerLevel level, BlockPos origin, int sizeX, int sizeZ, Set<Long> reshaped, int ring) {
        int x0 = origin.getX(), z0 = origin.getZ(), x1 = x0 + sizeX - 1, z1 = z0 + sizeZ - 1;
        Flora flora = sample(level, x0, z0, x1, z1, ring - 6, ring + 6);
        Block log = flora.mainLog();
        TreeGrower grower = growerFor(log);
        BlockState sapling = saplingFor(log);
        boolean mega = log == Blocks.DARK_OAK_LOG;
        // a tree crown covers about 25 columns: plant so the ring ends up about as wooded as outside
        double treeChance = Math.min(0.05, flora.treeCover() / 25.0);
        double plantChance = Math.min(0.6, flora.plantCover());
        var generator = level.getChunkSource().getGenerator();
        int trees = 0, plants = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (long key : reshaped) {
            int x = BlockPos.getX(key), z = BlockPos.getZ(key);
            int dx = Math.max(0, Math.max(x0 - x, x - x1));
            int dz = Math.max(0, Math.max(z0 - z, z - z1));
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 3) continue;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            BlockPos at = new BlockPos(x, top + 1, z);
            if (!level.getBlockState(at).isAir()) continue;
            BlockState ground = level.getBlockState(m.set(x, top, z));
            RandomSource rnd = RandomSource.create(BlendShape.hash(x, z, 77));
            double r = rnd.nextDouble();
            if (d >= 10 && r < treeChance && ground.is(BlockTags.DIRT) && roomForTree(level, at, mega)) {
                if (mega) {
                    for (BlockPos p : new BlockPos[] {at.east(), at.south(), at.south().east()}) {
                        if (level.getBlockState(p).isAir() && level.getBlockState(p.below()).is(BlockTags.DIRT)) {
                            level.setBlock(p, sapling, FLAGS);
                        }
                    }
                }
                level.setBlock(at, sapling, FLAGS);
                if (grower.growTree(level, generator, at, sapling, rnd)) {
                    trees++;
                } else if (!sapling.canSurvive(level, at)) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                }
                continue;
            }
            if (!flora.plants().isEmpty() && r < treeChance + plantChance) {
                BlockState plant = flora.plants().get(rnd.nextInt(flora.plants().size()));
                if (plant.canSurvive(level, at)) {
                    level.setBlock(at, plant, FLAGS);
                    plants++;
                }
            }
        }
        String summary = "wild trees=" + (log == null ? "none" : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(log).getPath())
                + " cover=" + Math.round(flora.treeCover() * 100) + "% plants=" + Math.round(flora.plantCover() * 100)
                + "% planted trees=" + trees + " plants=" + plants + " reshaped columns=" + reshaped.size();
        KingdomCore.LOGGER.info("TOWN_LAND {}", summary);
        return summary;
    }

    private static boolean roomForTree(ServerLevel level, BlockPos at, boolean mega) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = 0; dy <= 6; dy += 2) {
                    BlockState s = level.getBlockState(m.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz));
                    if (s.is(BlockTags.LOGS)) return false;
                    if (dy > 0 && !s.isAir() && !s.is(BlockTags.LEAVES) && !s.canBeReplaced()) return false;
                }
            }
        }
        return !mega || level.getBlockState(at.east().below()).is(BlockTags.DIRT);
    }
}
