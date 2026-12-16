package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/**
 * Builds a Twilight Forest style boss arena in the dungeon dimension:
 * a grassy courtyard with a nagastone plaza, mossy paths, broken pillars and walls, bushes and small trees,
 * ringed by a thorny hedge with tall forest beyond. An invisible barrier behind the hedge keeps players in.
 * Twilight Forest blocks are used when the mod is installed, with vanilla stand-ins otherwise.
 * Each run rebuilds its arena from scratch, which is the reset.
 */
public final class ArenaBuilder {
    /** Players stand at this Y. The floor is one below. */
    public static final int FLOOR_Y = 64;
    private static final int SCENERY = 14;
    private static final int CLEAR_HEIGHT = 34;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final BlockPos c;
    private final int radius;
    private final RandomSource random;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private ArenaBuilder(ServerLevel level, BlockPos center, int radius) {
        this.level = level;
        this.c = center;
        this.radius = radius;
        this.random = RandomSource.create(center.asLong());
    }

    /** Space the arena takes up, for clearing entities. */
    public static AABB bounds(BlockPos center, int radius) {
        int r = radius + SCENERY + 2;
        return new AABB(center.getX() - r, FLOOR_Y - 4, center.getZ() - r, center.getX() + r + 1, FLOOR_Y + CLEAR_HEIGHT, center.getZ() + r + 1);
    }

    public static void build(ServerLevel level, BlockPos center, int radius) {
        ArenaBuilder b = new ArenaBuilder(level, center, radius);
        b.clear();
        b.ground();
        b.plazaAndPaths();
        b.ruins();
        b.bushesAndTrees();
        b.hedgeAndBarrier();
        b.forest();
        b.groundCover();
        // Clean up items dropped by blocks we replaced (such as an old loot chest).
        List<Entity> leftovers = level.getEntitiesOfClass(Entity.class, bounds(center, radius), e -> !(e instanceof Player));
        for (Entity e : leftovers) e.discard();
    }

    // ------------------------------------------------------------ blocks

    /** A Twilight Forest block if installed, otherwise the vanilla fallback. */
    private static BlockState tf(String name, Block fallback) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("twilightforest", name);
        Block block = BuiltInRegistries.BLOCK.containsKey(id) ? BuiltInRegistries.BLOCK.get(id) : fallback;
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(LeavesBlock.PERSISTENT)) state = state.setValue(LeavesBlock.PERSISTENT, true);
        return state;
    }

    private static BlockState leaves(Block block) {
        return block.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    private void set(int dx, int y, int dz, BlockState state) {
        level.setBlock(pos.set(c.getX() + dx, y, c.getZ() + dz), state, FLAGS);
    }

    private BlockState get(int dx, int y, int dz) {
        return level.getBlockState(pos.set(c.getX() + dx, y, c.getZ() + dz));
    }

    private static int d2(int dx, int dz) {
        return dx * dx + dz * dz;
    }

    // ------------------------------------------------------------ steps

    private void clear() {
        int r = radius + SCENERY + 2;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int y = FLOOR_Y - 4; y < FLOOR_Y + CLEAR_HEIGHT; y++) {
                    if (!get(dx, y, dz).isAir()) set(dx, y, dz, air);
                }
            }
        }
    }

    private void ground() {
        int outer = radius + SCENERY;
        int o2 = outer * outer;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                if (d2(dx, dz) > o2) continue;
                set(dx, FLOOR_Y - 3, dz, Blocks.STONE.defaultBlockState());
                set(dx, FLOOR_Y - 2, dz, Blocks.DIRT.defaultBlockState());
                int roll = random.nextInt(100);
                BlockState top = roll < 6 ? Blocks.PODZOL.defaultBlockState()
                        : roll < 10 ? Blocks.COARSE_DIRT.defaultBlockState()
                        : roll < 13 ? Blocks.MOSS_BLOCK.defaultBlockState()
                        : Blocks.GRASS_BLOCK.defaultBlockState();
                set(dx, FLOOR_Y - 1, dz, top);
            }
        }
    }

    private void plazaAndPaths() {
        BlockState[] plaza = {
                tf("etched_nagastone", Blocks.CHISELED_STONE_BRICKS),
                tf("mossy_etched_nagastone", Blocks.MOSSY_STONE_BRICKS),
                tf("cracked_etched_nagastone", Blocks.CRACKED_STONE_BRICKS),
                Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                Blocks.STONE_BRICKS.defaultBlockState()};
        BlockState[] path = {
                Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
                Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                Blocks.CRACKED_STONE_BRICKS.defaultBlockState(),
                Blocks.STONE_BRICKS.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState()};
        int pathRing = radius * 45 / 100;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int d2 = d2(dx, dz);
                double d = Math.sqrt(d2);
                if (d <= 8) {
                    set(dx, FLOOR_Y - 1, dz, d >= 7 ? tf("nagastone", Blocks.POLISHED_ANDESITE) : plaza[random.nextInt(plaza.length)]);
                } else if (Math.abs(d - pathRing) <= 1.2 || ((Math.abs(dx) <= 1 || Math.abs(dz) <= 1) && d < radius - 2)) {
                    // A ring path and four paths out from the plaza. Some stones are missing.
                    if (random.nextInt(6) != 0) set(dx, FLOOR_Y - 1, dz, path[random.nextInt(path.length)]);
                }
            }
        }
    }

    private void ruins() {
        BlockState pillar = tf("nagastone_pillar", Blocks.STONE_BRICK_WALL);
        BlockState mossyPillar = tf("mossy_nagastone_pillar", Blocks.MOSSY_STONE_BRICK_WALL);
        BlockState crackedPillar = tf("cracked_nagastone_pillar", Blocks.STONE_BRICK_WALL);
        BlockState head = tf("nagastone_head", Blocks.CARVED_PUMPKIN);
        BlockState firefly = tf("firefly", Blocks.GLOW_LICHEN);
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        // Eight pillars in a ring, some broken, with lanterns at their feet and fireflies on their sides.
        int ring = radius * 64 / 100;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            int px = (int) Math.round(Math.cos(a) * ring);
            int pz = (int) Math.round(Math.sin(a) * ring);
            for (int bx = -1; bx <= 1; bx++) {
                for (int bz = -1; bz <= 1; bz++) {
                    set(px + bx, FLOOR_Y - 1, pz + bz, Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
                    if ((bx != 0 || bz != 0) && random.nextInt(3) == 0) {
                        set(px + bx, FLOOR_Y, pz + bz, random.nextBoolean() ? Blocks.MOSSY_STONE_BRICK_SLAB.defaultBlockState() : Blocks.STONE_BRICK_SLAB.defaultBlockState());
                    }
                }
            }
            boolean broken = i % 3 == 1;
            int height = broken ? 2 + random.nextInt(2) : 5 + random.nextInt(3);
            for (int y = 0; y < height; y++) {
                int roll = random.nextInt(4);
                set(px, FLOOR_Y + y, pz, roll == 0 ? mossyPillar : roll == 1 && broken ? crackedPillar : pillar);
            }
            if (!broken) {
                BlockState faced = head.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                        ? head.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.getNearest(-px, 0, -pz))
                        : head;
                set(px, FLOOR_Y + height, pz, faced);
            }
            Direction out = Direction.getNearest(px, 0, pz);
            set(px + out.getStepX(), FLOOR_Y, pz + out.getStepZ(), lantern);
            Direction in = out.getOpposite();
            BlockState fly = firefly.hasProperty(BlockStateProperties.FACING) ? firefly.setValue(BlockStateProperties.FACING, in) : firefly;
            set(px + in.getStepX(), FLOOR_Y + 2, pz + in.getStepZ(), fly);
        }

        // Broken stone walls in arcs between the pillars and the hedge.
        int wallRing = radius * 82 / 100;
        BlockState[] wall = {
                Blocks.MOSSY_STONE_BRICKS.defaultBlockState(),
                Blocks.CRACKED_STONE_BRICKS.defaultBlockState(),
                Blocks.STONE_BRICKS.defaultBlockState(),
                tf("mossy_underbrick", Blocks.MOSSY_COBBLESTONE)};
        for (int arc = 0; arc < 6; arc++) {
            double start = arc * Math.PI / 3 + 0.25;
            for (double a = start; a < start + 0.42; a += 0.5 / wallRing) {
                int wx = (int) Math.round(Math.cos(a) * wallRing);
                int wz = (int) Math.round(Math.sin(a) * wallRing);
                if (!get(wx, FLOOR_Y, wz).isAir()) continue;
                int h = 1 + random.nextInt(3);
                for (int y = 0; y < h; y++) set(wx, FLOOR_Y + y, wz, wall[random.nextInt(wall.length)]);
                if (random.nextInt(4) == 0) set(wx, FLOOR_Y + h, wz, Blocks.MOSSY_STONE_BRICK_SLAB.defaultBlockState());
                if (random.nextInt(5) == 0) set(wx, FLOOR_Y + h, wz, Blocks.MOSS_CARPET.defaultBlockState());
            }
        }
    }

    private void bushesAndTrees() {
        BlockState bush = tf("twilight_oak_leaves", Blocks.OAK_LEAVES);
        BlockState log = tf("twilight_oak_log", Blocks.OAK_LOG);
        // Leafy bushes around the plaza.
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + Math.PI / 6;
            int r = 12 + random.nextInt(3);
            blob((int) Math.round(Math.cos(a) * r), FLOOR_Y, (int) Math.round(Math.sin(a) * r), 1 + random.nextInt(2), bush);
        }
        // A few small trees between the pillars.
        int ring = radius * 64 / 100;
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2 + Math.PI / 4 + 0.35;
            tree((int) Math.round(Math.cos(a) * (ring - 4)), (int) Math.round(Math.sin(a) * (ring - 4)), 4 + random.nextInt(2), 2, log, bush);
        }
    }

    private void hedgeAndBarrier() {
        BlockState hedge = tf("hedge", Blocks.OAK_LEAVES);
        if (hedge.is(Blocks.OAK_LEAVES)) hedge = leaves(Blocks.OAK_LEAVES);
        BlockState top = leaves(Blocks.AZALEA_LEAVES);
        BlockState barrier = Blocks.BARRIER.defaultBlockState();
        int r2 = radius * radius;
        int hedgeOuter = (radius + 2) * (radius + 2);
        int barrierOuter = (radius + 3) * (radius + 3);
        int reach = radius + 3;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int d2 = d2(dx, dz);
                if (d2 > r2 && d2 <= hedgeOuter) {
                    int h = 4 + random.nextInt(2);
                    for (int y = 0; y < h; y++) set(dx, FLOOR_Y + y, dz, hedge);
                    if (random.nextInt(3) == 0) set(dx, FLOOR_Y + h, dz, top);
                } else if (d2 > hedgeOuter && d2 <= barrierOuter) {
                    for (int y = 0; y < 24; y++) set(dx, FLOOR_Y + y, dz, barrier);
                }
            }
        }
    }

    private void forest() {
        BlockState[] logs = {tf("twilight_oak_log", Blocks.OAK_LOG), tf("canopy_log", Blocks.SPRUCE_LOG), Blocks.DARK_OAK_LOG.defaultBlockState()};
        BlockState[] leaves = {tf("twilight_oak_leaves", Blocks.OAK_LEAVES), tf("canopy_leaves", Blocks.SPRUCE_LEAVES), leaves(Blocks.DARK_OAK_LEAVES)};
        int count = 34;
        for (int i = 0; i < count; i++) {
            double a = i * 2 * Math.PI / count + random.nextDouble() * 0.12;
            int r = radius + 6 + random.nextInt(SCENERY - 8);
            int kind = random.nextInt(logs.length);
            tree((int) Math.round(Math.cos(a) * r), (int) Math.round(Math.sin(a) * r),
                    8 + random.nextInt(6), 3 + random.nextInt(2), logs[kind], leaves[kind]);
        }
    }

    private void groundCover() {
        BlockState[] plants = {
                Blocks.SHORT_GRASS.defaultBlockState(), Blocks.SHORT_GRASS.defaultBlockState(), Blocks.SHORT_GRASS.defaultBlockState(),
                Blocks.FERN.defaultBlockState(),
                tf("moss_patch", Blocks.MOSS_CARPET),
                tf("clover_patch", Blocks.SHORT_GRASS),
                tf("fiddlehead", Blocks.FERN),
                tf("mayapple", Blocks.DANDELION),
                Blocks.POPPY.defaultBlockState(),
                Blocks.AZURE_BLUET.defaultBlockState(),
                Blocks.BROWN_MUSHROOM.defaultBlockState()};
        int outer = radius + SCENERY;
        int o2 = outer * outer;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = d2(dx, dz);
                if (d2 > o2 || d2 < 100) continue;
                if (!get(dx, FLOOR_Y, dz).isAir()) continue;
                BlockState below = get(dx, FLOOR_Y - 1, dz);
                if (!below.is(Blocks.GRASS_BLOCK) && !below.is(Blocks.PODZOL) && !below.is(Blocks.MOSS_BLOCK)) continue;
                // Sparse inside the arena so the floor stays readable, thicker in the forest.
                int chance = d2 <= radius * radius ? 22 : 45;
                if (random.nextInt(100) < chance) set(dx, FLOOR_Y, dz, plants[random.nextInt(plants.length)]);
            }
        }
    }

    // ------------------------------------------------------------ shapes

    private void tree(int x, int z, int height, int crown, BlockState log, BlockState leaves) {
        for (int y = 0; y < height; y++) set(x, FLOOR_Y + y, z, log);
        blob(x, FLOOR_Y + height - 1, z, crown, leaves);
        set(x, FLOOR_Y + height - 1, z, log);
    }

    private void blob(int x, int y, int z, int r, BlockState leaves) {
        for (int bx = -r; bx <= r; bx++) {
            for (int by = -r; by <= r; by++) {
                for (int bz = -r; bz <= r; bz++) {
                    double d = Math.sqrt(bx * bx + by * by * 1.6 + bz * bz);
                    if (d > r + 0.4 || (d > r - 0.6 && random.nextInt(3) == 0)) continue;
                    if (y + by < FLOOR_Y) continue;
                    if (get(x + bx, y + by, z + bz).isAir()) set(x + bx, y + by, z + bz, leaves);
                }
            }
        }
    }
}
