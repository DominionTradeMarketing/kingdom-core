package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Builds a round boss arena in the dungeon dimension: a stone brick floor with open sky,
 * ringed by reinforced deepslate walls. The Naga breaks blocks when it charges but can't break
 * reinforced deepslate, so the walls hold. Each run rebuilds its arena from scratch, which is the reset.
 */
public final class ArenaBuilder {
    /** Players stand at this Y. The floor is one below. */
    public static final int FLOOR_Y = 64;
    private static final int WALL_HEIGHT = 8;
    private static final int CLEAR_HEIGHT = 40;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private ArenaBuilder() {}

    /** Space the arena takes up, for clearing entities. */
    public static AABB bounds(BlockPos center, int radius) {
        int r = radius + 4;
        return new AABB(center.getX() - r, FLOOR_Y - 4, center.getZ() - r, center.getX() + r + 1, FLOOR_Y + CLEAR_HEIGHT, center.getZ() + r + 1);
    }

    public static void build(ServerLevel level, BlockPos center, int radius) {
        int outer = radius + 2;
        int clear = outer + 2;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();

        // Wipe whatever the last fight left behind.
        for (int dx = -clear; dx <= clear; dx++) {
            for (int dz = -clear; dz <= clear; dz++) {
                for (int y = FLOOR_Y - 2; y < FLOOR_Y + CLEAR_HEIGHT; y++) {
                    pos.set(center.getX() + dx, y, center.getZ() + dz);
                    if (!level.getBlockState(pos).isAir()) level.setBlock(pos, air, FLAGS);
                }
            }
        }

        int r2 = radius * radius;
        int o2 = outer * outer;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = dx * dx + dz * dz;
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                if (d2 <= r2) {
                    level.setBlock(pos.set(x, FLOOR_Y - 2, z), Blocks.STONE.defaultBlockState(), FLAGS);
                    level.setBlock(pos.set(x, FLOOR_Y - 1, z), floorBlock(dx, dz, d2), FLAGS);
                } else if (d2 <= o2) {
                    for (int y = FLOOR_Y - 2; y < FLOOR_Y + WALL_HEIGHT; y++) {
                        level.setBlock(pos.set(x, y, z), Blocks.REINFORCED_DEEPSLATE.defaultBlockState(), FLAGS);
                    }
                }
            }
        }

        // Clean up items dropped by blocks we replaced (such as an old loot chest).
        List<Entity> leftovers = level.getEntitiesOfClass(Entity.class, bounds(center, radius), e -> !(e instanceof Player));
        for (Entity e : leftovers) e.discard();
    }

    private static BlockState floorBlock(int dx, int dz, int d2) {
        if (d2 <= 9 && d2 >= 4) return Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        int hash = (dx * 73856093) ^ (dz * 19349663);
        return switch (Math.floorMod(hash, 8)) {
            case 0 -> Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
            case 1 -> Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
            case 2 -> Blocks.MOSS_BLOCK.defaultBlockState();
            default -> Blocks.STONE_BRICKS.defaultBlockState();
        };
    }
}
