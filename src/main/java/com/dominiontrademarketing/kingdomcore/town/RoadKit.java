package com.dominiontrademarketing.kingdomcore.town;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * What the wild roads (wild/WildRoads) share with the town's own outskirts roads: where those roads end, and the same
 * quiet block edits, so a road looks and behaves the same on both sides of the hand-over.
 */
public final class RoadKit {
    private RoadKit() {}

    /** A town road's far end in the world: where it stops and which way it was heading (unit steps, may be 0). */
    public record End(int x, int z, int dirX, int dirZ) {}

    /** The outskirts roads' ends, or none before the town is placed. */
    public static List<End> roadEnds(MinecraftServer server) {
        List<End> out = new ArrayList<>();
        BlockPos origin = KingdomData.get(server).townOrigin();
        OutskirtsBuilder.Plan plan = origin == null ? null : OutskirtsBuilder.load(server);
        if (plan == null) return out;
        for (List<int[]> road : plan.roads()) {
            if (road.size() < 2) continue;
            int[] last = road.get(road.size() - 1), prev = road.get(road.size() - 2);
            out.add(new End(origin.getX() + last[0], origin.getZ() + last[1],
                    Integer.signum(last[0] - prev[0]), Integer.signum(last[1] - prev[1])));
        }
        return out;
    }

    /** The middle of the town, or null before it is placed. */
    public static BlockPos townMiddle(MinecraftServer server) {
        BlockPos origin = KingdomData.get(server).townOrigin();
        TownBuilder.Meta meta = origin == null ? null : TownBuilder.loadMeta(server);
        return meta == null ? null : origin.offset(meta.sizeX() / 2, 0, meta.sizeZ() / 2);
    }

    /** The top block of the land at a column: under trees and plants; a water column gives its top water block. */
    public static int naturalTop(ServerLevel level, int x, int z) {
        return TownBuilder.naturalTop(level, x, z);
    }

    public static void set(ServerLevel level, BlockPos pos, BlockState state) {
        TownBuilder.setQuiet(level, pos, state);
    }

    /** Clears from just above {@code y} up {@code up} blocks; a tree that is cut into goes whole. */
    public static void clearAbove(ServerLevel level, int x, int y, int z, int up) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        for (int yy = y + 1; yy <= y + up; yy++) {
            BlockState s = level.getBlockState(m.setY(yy));
            if (s.isAir()) continue;
            if (TownBuilder.isTree(s)) TownBuilder.removeTree(level, m.immutable());
            else TownBuilder.remove(level, m.immutable());
        }
    }

    /** A spruce wall sign on the {@code face} side of the block behind it, with up to four lines. */
    public static void sign(ServerLevel level, BlockPos at, Direction face, List<String> lines) {
        TownLabels.putSign(level, at, new TownBuilder.Sign(at, "minecraft:spruce_wall_sign", face.getSerializedName(), lines));
    }
}
