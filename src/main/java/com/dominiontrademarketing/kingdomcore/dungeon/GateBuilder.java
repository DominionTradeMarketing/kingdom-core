package com.dominiontrademarketing.kingdomcore.dungeon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * A boss gate shrine in the overworld, in its boss's arena theme: a round paved yard on a stone footing,
 * a ring of six pillars with lights, an archway facing town and a glowing gate stone in the middle.
 * Players step onto the gate stone to get the Enter buttons. About 19 blocks across, inside the gate's protected zone.
 */
public final class GateBuilder {
    public static final int RADIUS = 8;
    private static final int CLEAR_ABOVE = 16;
    private static final int MAX_FOOTING = 24;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final int cx;
    private final int floorY;
    private final int cz;
    private final ArenaTheme t;
    private final RandomSource random;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private GateBuilder(ServerLevel level, int x, int floorY, int z, ArenaTheme theme) {
        this.level = level;
        this.cx = x;
        this.floorY = floorY;
        this.cz = z;
        this.t = theme;
        this.random = RandomSource.create(BlockPos.asLong(x, floorY, z));
    }

    /**
     * Builds the shrine with its floor at {@code floorY} (the ground block's Y) and its arch facing
     * {@code bearingToTown} (compass degrees). Returns the gate point: the block players stand in at the center.
     */
    public static BlockPos build(ServerLevel level, int x, int floorY, int z, String theme, double bearingToTown) {
        if ("naga".equals(theme)) return NagaShrine.build(level, x, floorY, z, bearingToTown);
        GateBuilder b = new GateBuilder(level, x, floorY, z, ArenaTheme.get(theme));
        b.yard();
        b.pillars();
        b.arch(bearingToTown);
        b.gateStone();
        return new BlockPos(x, floorY + 1, z);
    }

    private void set(int dx, int y, int dz, BlockState state) {
        level.setBlock(pos.set(cx + dx, y, cz + dz), state, FLAGS);
    }

    private BlockState get(int dx, int y, int dz) {
        return level.getBlockState(pos.set(cx + dx, y, cz + dz));
    }

    private BlockState pick(BlockState[] states) {
        return states[random.nextInt(states.length)];
    }

    /** True for ground that can hold the footing up: not air, water, leaves or plants. */
    private boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !s.is(net.minecraft.tags.BlockTags.LEAVES) && s.isSolid();
    }

    private void yard() {
        int r2 = (RADIUS + 1) * (RADIUS + 1);
        for (int dx = -RADIUS - 1; dx <= RADIUS + 1; dx++) {
            for (int dz = -RADIUS - 1; dz <= RADIUS + 1; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > r2) continue;
                double d = Math.sqrt(d2);
                // Clear trees, snow and hillside above the yard.
                for (int y = floorY + 1; y <= floorY + CLEAR_ABOVE; y++) {
                    if (!get(dx, y, dz).isAir()) set(dx, y, dz, Blocks.AIR.defaultBlockState());
                }
                // A footing down to solid ground, so the yard never floats.
                for (int y = floorY - 1, n = 0; y > level.getMinBuildHeight() && n < MAX_FOOTING && !solid(get(dx, y, dz)); y--, n++) {
                    set(dx, y, dz, n < 1 ? t.under : t.base);
                }
                BlockState floor;
                if (d <= 2.5) floor = pick(t.plaza);
                else if (d <= 3.5) floor = t.plazaEdge;
                else if (d > RADIUS + 0.4) floor = t.pillarBase;
                else floor = random.nextInt(5) == 0 ? pick(t.top) : pick(t.path);
                // Ground blocks that need light or air above (grass, snow) look odd under nothing, but all are full blocks, so fine.
                set(dx, floorY, dz, floor);
            }
        }
    }

    private void pillars() {
        int ring = RADIUS - 2;
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 6 + i * Math.PI / 3;
            int px = (int) Math.round(Math.cos(a) * ring);
            int pz = (int) Math.round(Math.sin(a) * ring);
            set(px, floorY, pz, t.pillarBase);
            int height = 4 + random.nextInt(2);
            for (int y = 1; y <= height; y++) set(px, floorY + y, pz, random.nextInt(4) == 0 ? t.pillarAlt : t.pillar);
            if (t.pillarHead != null) {
                BlockState head = t.pillarHead.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                        ? t.pillarHead.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.getNearest(px, 0, pz))
                        : t.pillarHead;
                set(px, floorY + height + 1, pz, head);
            }
            Direction in = Direction.getNearest(-px, 0, -pz);
            set(px + in.getStepX(), floorY + 1, pz + in.getStepZ(), t.light);
        }
    }

    /** Two tall posts and a lintel on the yard's edge, on the side that faces town. */
    private void arch(double bearingToTown) {
        double r = Math.toRadians(bearingToTown);
        // Compass bearing to x/z: east is +x, north is -z.
        Direction out = Direction.getNearest(Math.sin(r), 0, -Math.cos(r));
        Direction side = out.getClockWise();
        int ox = out.getStepX() * RADIUS;
        int oz = out.getStepZ() * RADIUS;
        int h = 6;
        for (int s = -2; s <= 2; s += 4) {
            int x = ox + side.getStepX() * s;
            int z = oz + side.getStepZ() * s;
            set(x, floorY, z, t.pillarBase);
            for (int y = 1; y <= h; y++) set(x, floorY + y, z, t.pillar);
        }
        for (int s = -2; s <= 2; s++) {
            set(ox + side.getStepX() * s, floorY + h + 1, oz + side.getStepZ() * s, s == 0 ? t.plazaEdge : pick(t.wall));
        }
        set(ox, floorY + h + 2, oz, t.wallSlab);
        // Lights on both sides of the way in.
        for (int s = -3; s <= 3; s += 6) set(ox + side.getStepX() * s, floorY + 1, oz + side.getStepZ() * s, t.light);
    }

    /** The glowing stone players step on, ringed by the theme's plaza edge. */
    private void gateStone() {
        set(0, floorY, 0, Blocks.CRYING_OBSIDIAN.defaultBlockState());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            set(d.getStepX() * 2, floorY, d.getStepZ() * 2, t.plazaEdge);
        }
        // Four low lights at the corners of the inner circle.
        for (int sx = -2; sx <= 2; sx += 4) {
            for (int sz = -2; sz <= 2; sz += 4) set(sx, floorY + 1, sz, t.light);
        }
    }
}
