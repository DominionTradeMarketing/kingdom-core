package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Containers;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

/**
 * Builds, upgrades and removes kingdom modules a little every tick, layer by layer, so the server never stalls.
 * Every job is a list of block changes worked out up front.
 */
public final class ModuleBuilder {
    private static final long TICK_BUDGET_NANOS = 8_000_000L;
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final Deque<Job> JOBS = new ArrayDeque<>();

    private ModuleBuilder() {}

    public record Op(BlockPos pos, BlockState state) {}

    /** A queued build. {@code done} runs on the server thread when the last block is set. */
    public static final class Job {
        final ServerLevel level;
        final List<Op> ops;
        final Runnable done;
        /** Where anyone caught inside the building goes (outside its front door), or null to climb out on top. */
        @Nullable final BlockPos exit;
        int next;

        Job(ServerLevel level, List<Op> ops, Runnable done, @Nullable BlockPos exit) {
            this.level = level;
            this.ops = ops;
            this.done = done;
            this.exit = exit;
        }
    }

    public static void queue(ServerLevel level, List<Op> ops, @Nullable Runnable done) {
        queue(level, ops, done, null);
    }

    public static void queue(ServerLevel level, List<Op> ops, @Nullable Runnable done, @Nullable BlockPos exit) {
        JOBS.add(new Job(level, ops, done == null ? () -> {} : done, exit));
    }

    /**
     * The spot outside a building's front door, past the edge of its footprint, on the ground: where people standing in
     * the way are sent while it goes up, so nobody ends up shut in a wall, an attic or a tower.
     */
    public static BlockPos exitSpot(ServerLevel level, com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition def, int buildLevel,
                                    BlockPos origin, int rot) {
        int[] d = def.level(buildLevel).marks().getOrDefault("door", new int[] {def.sizeX() / 2, 1, def.sizeZ() - 1});
        BlockPos door = ModuleBlocks.toWorld(def, origin, rot, d[0], d[1], d[2]);
        BlockPos ahead = ModuleBlocks.toWorld(def, origin, rot, d[0], d[1], d[2] + 1);
        int dx = Integer.signum(ahead.getX() - door.getX());
        int dz = Integer.signum(ahead.getZ() - door.getZ());
        if (dx == 0 && dz == 0) dz = 1;
        int w = com.dominiontrademarketing.kingdomcore.rules.ModuleShape.width(def.sizeX(), def.sizeZ(), rot);
        int dep = com.dominiontrademarketing.kingdomcore.rules.ModuleShape.depth(def.sizeX(), def.sizeZ(), rot);
        int x = door.getX();
        int z = door.getZ();
        for (int i = 0; i < 128 && x >= origin.getX() && x < origin.getX() + w && z >= origin.getZ() && z < origin.getZ() + dep; i++) {
            x += dx;
            z += dz;
        }
        x += 2 * dx;
        z += 2 * dz;
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (y <= level.getMinBuildHeight()) y = origin.getY() + 1;
        return new BlockPos(x, y, z);
    }

    /**
     * Sends everyone standing in a building's box (players, NPCs, mobs) out to {@code exit} before it is built,
     * players facing the building. Returns how many players were moved.
     */
    public static int evacuate(ServerLevel level, int minX, int minZ, int maxX, int maxZ, int minY, int maxY, BlockPos exit) {
        AABB box = new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
        double cx = (minX + maxX + 1) / 2.0;
        double cz = (minZ + maxZ + 1) / 2.0;
        float yaw = (float) Math.toDegrees(Math.atan2(-(cx - (exit.getX() + 0.5)), cz - (exit.getZ() + 0.5)));
        int players = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (e.isPassenger()) continue;
            // the clan's own NPCs (the Steward in the Keep) stay at their posts: they can't be hurt, ClanNpcs.sync puts
            // them back on their spot when the build ends, and sending them outside lost the Steward (batch play test
            // 2026-12-18, right after a tier-up rebuild)
            if (clanNpc(e)) continue;
            if (e instanceof net.minecraft.server.level.ServerPlayer sp) {
                if (sp.isSpectator()) continue;
                sp.connection.teleport(exit.getX() + 0.5, exit.getY(), exit.getZ() + 0.5, yaw, 15f);
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal("Builders at work! You were moved out of the way.")
                        .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
                players++;
            } else {
                e.teleportTo(exit.getX() + 0.5, exit.getY(), exit.getZ() + 0.5);
            }
        }
        return players;
    }

    /** One of a clan's hired NPCs (see {@link ClanNpcs#TAG}). */
    static boolean clanNpc(net.minecraft.world.entity.Entity e) {
        return !e.getPersistentData().getString(ClanNpcs.TAG).isEmpty();
    }

    public static boolean busy() {
        return !JOBS.isEmpty();
    }

    /** Runs every queued job to the end right now (boot test only). */
    public static void finishAll() {
        while (!JOBS.isEmpty()) {
            Job job = JOBS.peek();
            while (job.next < job.ops.size()) step(job);
            finish(JOBS.poll());
        }
    }

    public static void tick(MinecraftServer server) {
        if (JOBS.isEmpty()) return;
        long start = System.nanoTime();
        while (!JOBS.isEmpty() && System.nanoTime() - start < TICK_BUDGET_NANOS) {
            Job job = JOBS.peek();
            for (int i = 0; i < 64 && job.next < job.ops.size(); i++) step(job);
            if (job.next >= job.ops.size()) {
                finish(JOBS.poll());
            }
        }
        Job job = JOBS.peek();
        if (job != null && job.next > 0 && job.next < job.ops.size() && server.getTickCount() % 4 == 0) {
            BlockPos p = job.ops.get(job.next - 1).pos();
            job.level.sendParticles(ParticleTypes.END_ROD, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0.01);
            if (server.getTickCount() % 16 == 0) job.level.playSound(null, p, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.6f, 1f);
        }
    }

    private static void step(Job job) {
        Op op = job.ops.get(job.next++);
        BlockState current = job.level.getBlockState(op.pos());
        if (current == op.state()) return;
        if (job.level.getBlockEntity(op.pos()) instanceof Container c && !c.isEmpty()) {
            // never wipe a chest someone filled: drop what's in it first
            Containers.dropContents(job.level, op.pos(), c);
        }
        job.level.setBlock(op.pos(), op.state(), FLAGS);
        if (!op.state().getCollisionShape(job.level, op.pos()).isEmpty()) {
            // anyone standing where a wall or floor just went (the builder, the Steward, a passing mob) climbs out on
            // top instead of being walled in and suffocating
            // (clan NPCs can't be hurt and are put back on their spot when the build ends)
            for (LivingEntity e : job.level.getEntitiesOfClass(LivingEntity.class, new AABB(op.pos()))) if (!clanNpc(e)) liftOut(job.level, e, job.exit);
        }
    }

    private static void liftOut(ServerLevel level, LivingEntity e, @Nullable BlockPos exit) {
        if (level.noCollision(e, e.getBoundingBox())) return;
        if (exit != null) {
            e.teleportTo(exit.getX() + 0.5, exit.getY(), exit.getZ() + 0.5);
            return;
        }
        for (int up = 1; up <= 64; up++) {
            double y = Math.floor(e.getY()) + up;
            if (level.noCollision(e, e.getBoundingBox().move(0, y - e.getY(), 0))) {
                e.teleportTo(e.getX(), y, e.getZ());
                return;
            }
        }
    }

    private static void finish(Job job) {
        // fences, panes, bars and walls join up with their neighbours now that everything is in place
        for (Op op : job.ops) {
            BlockState s = job.level.getBlockState(op.pos());
            if (s.getBlock() instanceof CrossCollisionBlock || s.getBlock() instanceof WallBlock) {
                BlockState fixed = Block.updateFromNeighbourShapes(s, job.level, op.pos());
                if (fixed != s) job.level.setBlock(op.pos(), fixed, FLAGS);
            }
        }
        if (!job.ops.isEmpty()) {
            BlockPos p = job.ops.get(job.ops.size() - 1).pos();
            job.level.playSound(null, p, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.2f);
        }
        try {
            job.done.run();
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.error("Kingdom build finish step failed", e);
        }
    }

    /**
     * True if a block in the world is still the template's block. Properties that change on their own when
     * neighbours change (pane, fence, bar and wall connections, stair corners, waterlogging, snowy grass,
     * leaf distance) are ignored, so a pane that joined up with its neighbour still counts as untouched.
     */
    public static boolean same(BlockState world, BlockState template) {
        if (world == template) return true;
        if (world.getBlock() != template.getBlock()) return false;
        for (net.minecraft.world.level.block.state.properties.Property<?> p : template.getProperties()) {
            if (SHAPE_PROPERTIES.contains(p)) continue;
            if (!world.hasProperty(p) || !world.getValue(p).equals(template.getValue(p))) return false;
        }
        return true;
    }

    private static final java.util.Set<net.minecraft.world.level.block.state.properties.Property<?>> SHAPE_PROPERTIES = java.util.Set.of(
            net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.UP,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH_WALL,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST_WALL,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH_WALL,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST_WALL,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.STAIRS_SHAPE,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.DISTANCE,
            net.minecraft.world.level.block.state.properties.BlockStateProperties.IN_WALL);

    /** True for blocks a module may clear or build over: terrain, plants, trees, water. */
    public static boolean natural(BlockState s) {
        if (s.isAir() || s.canBeReplaced()) return true;
        return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS)
                || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE) || s.is(BlockTags.TERRACOTTA) || s.is(Tags.Blocks.ORES)
                || s.is(Blocks.GRAVEL) || s.is(BlockTags.CORAL_BLOCKS) || s.is(Blocks.CLAY) || s.is(Blocks.MOSS_BLOCK)
                || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK)
                || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.BAMBOO) || s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE)
                || s.is(Blocks.POINTED_DRIPSTONE) || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.CALCITE)
                || s.is(Blocks.TUFF) || s.is(Blocks.AMETHYST_BLOCK) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.MAGMA_BLOCK)
                // world features: boulders (Regions Unexplored makes cobblestone ones; the agent play test hit one), pumpkin and melon patches, bee nests
                || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON) || s.is(Blocks.BEE_NEST)
                || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.MUD) || s.is(Blocks.PACKED_MUD) || s.is(Blocks.SCULK);
    }

    /** The y of the top solid ground block at x z (leaves and plants don't count). */
    public static int groundY(ServerLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
    }

    /**
     * The block changes to place a fresh module: clear natural blocks inside its box above the ground layer,
     * fill gaps under its footprint with the theme's foundation, then the template bottom-up.
     *
     * @param pad true for buildings (clear and level the whole footprint), false for decor (template blocks only)
     */
    public static List<Op> placeOps(ServerLevel level, Map<BlockPos, BlockState> template, BlockPos origin, int width, int depth,
                                    int height, boolean pad, BlockState foundation, int maxFoundation) {
        return placeOps(level, template, origin, width, depth, height, pad, foundation, maxFoundation, p -> false);
    }

    /**
     * The same, where {@code goingAway} blocks are taken away earlier in the same build (an old wall ring): the
     * foundation reaches down through them to the real ground instead of stopping on them.
     */
    public static List<Op> placeOps(ServerLevel level, Map<BlockPos, BlockState> template, BlockPos origin, int width, int depth,
                                    int height, boolean pad, BlockState foundation, int maxFoundation,
                                    java.util.function.Predicate<BlockPos> goingAway) {
        List<Op> ops = new ArrayList<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        if (pad) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    int wx = origin.getX() + x;
                    int wz = origin.getZ() + z;
                    // foundation under the footprint where the ground dips
                    for (int dy = 1; dy <= maxFoundation; dy++) {
                        BlockPos p = new BlockPos(wx, origin.getY() - dy, wz);
                        BlockState s = level.getBlockState(p);
                        if (!s.isAir() && !s.canBeReplaced() && !goingAway.test(p)) break;
                        ops.add(new Op(p, foundation));
                    }
                    // clear trees, plants and raised ground above the ground layer
                    for (int y = origin.getY() + 1; y <= origin.getY() + height + 6; y++) {
                        BlockPos p = new BlockPos(wx, y, wz);
                        if (template.containsKey(p)) continue;
                        BlockState s = level.getBlockState(p);
                        if (!s.isAir() && natural(s)) ops.add(new Op(p, air));
                    }
                }
            }
            // reverse the foundation part so it builds from the bottom up
            java.util.Collections.reverse(ops);
        }
        for (Map.Entry<BlockPos, BlockState> e : template.entrySet()) ops.add(new Op(e.getKey(), e.getValue()));
        return ops;
    }

    /**
     * The block changes to go from one template to another on the same spot (upgrade or re-theme).
     * Blocks the old template placed and nobody changed are rewritten. Blocks players added or changed stay.
     *
     * @return the changes, and how many player blocks were kept in {@code kept[0]}
     */
    public static List<Op> changeOps(ServerLevel level, Map<BlockPos, BlockState> before, Map<BlockPos, BlockState> after, int[] kept) {
        List<Op> ops = new ArrayList<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (Map.Entry<BlockPos, BlockState> e : after.entrySet()) {
            BlockPos p = e.getKey();
            BlockState world = level.getBlockState(p);
            BlockState old = before.get(p);
            if (same(world, e.getValue())) continue;
            if (old != null ? same(world, old) || world.isAir() : natural(world)) {
                ops.add(new Op(p, e.getValue()));
            } else {
                kept[0]++;
            }
        }
        // blocks only the old template had: remove them if they are still as placed
        List<Op> removals = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> e : before.entrySet()) {
            if (after.containsKey(e.getKey()) || e.getValue().isAir()) continue;
            if (same(level.getBlockState(e.getKey()), e.getValue())) removals.add(new Op(e.getKey(), air));
        }
        // top down, so nothing is left floating mid-way
        removals.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        ops.addAll(0, removals);
        return ops;
    }

    /** The block changes to take a module away: its untouched template blocks go, the ground layer turns to grass. */
    public static List<Op> removeOps(ServerLevel level, Map<BlockPos, BlockState> template, int groundY) {
        List<Op> ops = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> e : template.entrySet()) {
            if (e.getValue().isAir()) continue;
            if (!same(level.getBlockState(e.getKey()), e.getValue())) continue;
            BlockState to = e.getKey().getY() == groundY ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState();
            ops.add(new Op(e.getKey(), to));
        }
        ops.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        return ops;
    }

    /** Containers with items in them inside a set of positions (they're dropped before being replaced). */
    public static boolean hasFilledContainer(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Container c && !c.isEmpty();
    }

    public static void reset() {
        JOBS.clear();
    }
}
