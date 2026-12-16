package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.land.Land;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Blocks enemies put up for a few seconds (the Warden's vine wall). Only placed in air in open wild land,
 * and removed again on time if they're still there. Server restarts clear the list, so walls are short-lived on purpose.
 */
public final class TempBlocks {
    private record Placed(ServerLevel level, BlockPos pos, BlockState state, long removeAt) {}

    private static final List<Placed> PLACED = new ArrayList<>();

    private TempBlocks() {}

    /** @return true if the block was placed */
    public static boolean place(ServerLevel level, BlockPos pos, BlockState state, int ticks) {
        if (!level.getBlockState(pos).isAir()) return false;
        if (Land.ownerAt(level.getServer(), level.dimension(), pos) != null) return false;
        level.setBlock(pos, state, 3);
        PLACED.add(new Placed(level, pos.immutable(), state, level.getGameTime() + ticks));
        return true;
    }

    public static void tick(MinecraftServer server) {
        for (Iterator<Placed> it = PLACED.iterator(); it.hasNext(); ) {
            Placed p = it.next();
            if (p.level().getGameTime() < p.removeAt()) continue;
            if (p.level().getBlockState(p.pos()).is(p.state().getBlock())) {
                p.level().setBlock(p.pos(), Blocks.AIR.defaultBlockState(), 3);
            }
            it.remove();
        }
    }

    /** On server stop: take down any wall still standing. */
    public static void reset() {
        for (Placed p : PLACED) {
            if (p.level().getBlockState(p.pos()).is(p.state().getBlock())) p.level().setBlock(p.pos(), Blocks.AIR.defaultBlockState(), 3);
        }
        PLACED.clear();
    }
}
