package com.dominiontrademarketing.kingdomcore.town;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * CI check: can a player walk from the town spawn to every NPC and every place in town.json?
 * "Walk" means no jumping: going up one block is only allowed onto stairs, slabs or carpet,
 * or by climbing a ladder. Dropping down up to 3 blocks is fine.
 */
public final class TownWalk {
    private TownWalk() {}

    private static final int FREE = 1, SUPPORT = 2, STEP = 4, LADDER = 8;

    public static String run(ServerLevel level, TownBuilder.Meta meta, BlockPos origin) {
        int sx = meta.sizeX(), sy = meta.height() + 4, sz = meta.sizeZ();
        byte[] kind = new byte[sx * sy * sz];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = 0; x < sx; x++) {
            for (int z = 0; z < sz; z++) {
                for (int y = 0; y < sy; y++) {
                    m.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
                    kind[idx(x, y, z, sy, sz)] = classify(level, m, level.getBlockState(m));
                }
            }
        }
        boolean[] seen = new boolean[kind.length];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        BlockPos sp = meta.spawn();
        for (int y = sp.getY() - 2; y < sp.getY() + 4; y++) {
            if (stand(kind, sp.getX(), y, sp.getZ(), sx, sy, sz)) {
                seen[idx(sp.getX(), y, sp.getZ(), sy, sz)] = true;
                queue.add(new int[] {sp.getX(), y, sp.getZ()});
                break;
            }
        }
        if (queue.isEmpty()) return "FAIL can't stand at spawn " + sp.toShortString();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[] dys = {0, 1, -1, -2, -3};
        int reached = 0;
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            int x = c[0], y = c[1], z = c[2];
            reached++;
            if ((kind[idx(x, y, z, sy, sz)] & LADDER) != 0 && stand(kind, x, y + 1, z, sx, sy, sz)) {
                visit(seen, queue, x, y + 1, z, sy, sz);
            }
            for (int[] d : dirs) {
                int nx = x + d[0], nz = z + d[1];
                for (int dy : dys) {
                    int ny = y + dy;
                    if (!stand(kind, nx, ny, nz, sx, sy, sz)) continue;
                    if (dy == 1) {
                        if (!free(kind, x, y + 2, z, sx, sy, sz)) break;
                        boolean stepUp = (kind[idx(nx, ny - 1, nz, sy, sz)] & STEP) != 0
                                || (kind[idx(x, y - 1, z, sy, sz)] & STEP) != 0
                                || (kind[idx(x, y, z, sy, sz)] & LADDER) != 0;
                        if (!stepUp) break;
                    }
                    if (dy < 0) {
                        boolean clear = true;
                        for (int yy = ny; yy <= y + 1; yy++) clear &= free(kind, nx, yy, nz, sx, sy, sz);
                        if (!clear) continue;
                    }
                    visit(seen, queue, nx, ny, nz, sy, sz);
                    break;
                }
            }
        }
        Map<String, BlockPos> targets = new LinkedHashMap<>(meta.npcs());
        targets.putAll(meta.places());
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, BlockPos> t : targets.entrySet()) {
            BlockPos p = t.getValue();
            boolean ok = false;
            for (int dx = -1; dx <= 1 && !ok; dx++)
                for (int dz = -1; dz <= 1 && !ok; dz++)
                    for (int dy = -1; dy <= 1 && !ok; dy++) {
                        int x = p.getX() + dx, y = p.getY() + dy, z = p.getZ() + dz;
                        if (in(x, y, z, sx, sy, sz) && seen[idx(x, y, z, sy, sz)]) ok = true;
                    }
            KingdomCore.LOGGER.info("TOWN_WALK {} at {}: {}", t.getKey(), p.toShortString(), ok ? "reachable" : "CAN'T WALK THERE");
            if (!ok) missing.add(t.getKey());
        }
        return (missing.isEmpty() ? "OK" : "FAIL") + " reached=" + reached + " targets=" + targets.size() + " unreachable=" + missing;
    }

    private static void visit(boolean[] seen, ArrayDeque<int[]> q, int x, int y, int z, int sy, int sz) {
        int i = idx(x, y, z, sy, sz);
        if (!seen[i]) {
            seen[i] = true;
            q.add(new int[] {x, y, z});
        }
    }

    private static byte classify(ServerLevel level, BlockPos pos, BlockState s) {
        if (s.is(Blocks.LADDER)) return FREE | LADDER;
        if (s.getBlock() instanceof DoorBlock) return FREE;
        if (!s.getFluidState().isEmpty() && s.getCollisionShape(level, pos).isEmpty()) return 0; // water: swim, not walk
        if (s.getCollisionShape(level, pos).isEmpty()) return FREE;
        int k = 0;
        // fences and walls are 1.5 high: you can't step onto them
        if (!(s.getBlock() instanceof FenceBlock || s.getBlock() instanceof WallBlock || s.getBlock() instanceof FenceGateBlock)) k |= SUPPORT;
        if (s.getBlock() instanceof StairBlock || s.getBlock() instanceof SlabBlock) k |= STEP;
        if (s.getBlock() instanceof CarpetBlock) k = SUPPORT | STEP | FREE;
        return (byte) k;
    }

    private static boolean stand(byte[] k, int x, int y, int z, int sx, int sy, int sz) {
        if (!in(x, y - 1, z, sx, sy, sz) || !in(x, y + 1, z, sx, sy, sz)) return false;
        int feet = k[idx(x, y, z, sy, sz)], head = k[idx(x, y + 1, z, sy, sz)], below = k[idx(x, y - 1, z, sy, sz)];
        if ((feet & FREE) == 0 || (head & FREE) == 0) return false;
        if ((feet & SUPPORT) != 0 && (feet & STEP) == 0) return false;
        return (below & SUPPORT) != 0 || (feet & LADDER) != 0 || (below & LADDER) != 0;
    }

    private static boolean free(byte[] k, int x, int y, int z, int sx, int sy, int sz) {
        return in(x, y, z, sx, sy, sz) && (k[idx(x, y, z, sy, sz)] & FREE) != 0;
    }

    private static boolean in(int x, int y, int z, int sx, int sy, int sz) {
        return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz;
    }

    private static int idx(int x, int y, int z, int sy, int sz) {
        return (x * sz + z) * sy + y;
    }
}
