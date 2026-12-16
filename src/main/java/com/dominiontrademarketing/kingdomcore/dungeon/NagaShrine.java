package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Naga's gate: a swampy stone yard with a giant serpent coiled around it. Its body dives in and out of the
 * ground in three humps, its tail curls up one side of the way in, and its neck rises up the other into a big
 * hooded snake head over the entrance, jaws open, glowing fangs and a forked red tongue pointing at town.
 * Venom-green pools glow in the floor. About 25 blocks across, inside the gate's 16-block protected zone.
 *
 * <p>Coordinates here are local: {@code f} runs out of the shrine toward town, {@code s} to its side.
 */
final class NagaShrine {
    static final int RADIUS = 12;
    private static final int CLEAR_ABOVE = 18;
    private static final int MAX_FOOTING = 24;
    private static final int RING = 10;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final int cx, floorY, cz;
    private final Direction out, side;
    private final ArenaTheme t;
    private final RandomSource random;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    // Serpent palette: dark green scales with a lime diamond pattern, a pale belly, a bright hood.
    private final BlockState scale = Blocks.GREEN_TERRACOTTA.defaultBlockState();
    private final BlockState stripe = Blocks.LIME_TERRACOTTA.defaultBlockState();
    private final BlockState belly = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private final BlockState head = Blocks.GREEN_CONCRETE.defaultBlockState();
    private final BlockState hood = Blocks.LIME_TERRACOTTA.defaultBlockState();
    private final BlockState eye = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private final BlockState fang = Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.DOWN);
    private final BlockState tongue = Blocks.RED_CONCRETE.defaultBlockState();
    private final BlockState venomGlow = Blocks.VERDANT_FROGLIGHT.defaultBlockState();
    private final BlockState venomGlass = Blocks.LIME_STAINED_GLASS.defaultBlockState();

    private NagaShrine(ServerLevel level, int x, int floorY, int z, double bearingToTown) {
        this.level = level;
        this.cx = x;
        this.floorY = floorY;
        this.cz = z;
        double r = Math.toRadians(bearingToTown);
        this.out = Direction.getNearest(Math.sin(r), 0, -Math.cos(r)); // east is +x, north is -z
        this.side = out.getClockWise();
        this.t = ArenaTheme.get("naga");
        this.random = RandomSource.create(BlockPos.asLong(x, floorY, z));
    }

    static BlockPos build(ServerLevel level, int x, int floorY, int z, double bearingToTown) {
        NagaShrine b = new NagaShrine(level, x, floorY, z, bearingToTown);
        b.yard();
        b.venomPools();
        b.candles();
        b.hedgeRing();
        b.serpent();
        b.head();
        b.gateStone();
        return new BlockPos(x, floorY + 1, z);
    }

    // ------------------------------------------------------------ blocks

    private BlockPos.MutableBlockPos at(int f, int y, int s) {
        return pos.set(cx + out.getStepX() * f + side.getStepX() * s, floorY + y, cz + out.getStepZ() * f + side.getStepZ() * s);
    }

    private void set(int f, int y, int s, BlockState state) {
        level.setBlock(at(f, y, s), state, FLAGS);
    }

    private BlockState get(int f, int y, int s) {
        return level.getBlockState(at(f, y, s));
    }

    private BlockState pick(BlockState[] states) {
        return states[random.nextInt(states.length)];
    }

    private boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !s.is(net.minecraft.tags.BlockTags.LEAVES) && s.isSolid();
    }

    // ------------------------------------------------------------ yard

    private void yard() {
        BlockState[] swamp = {
                b(Blocks.MOSSY_STONE_BRICKS), b(Blocks.MOSSY_STONE_BRICKS), b(Blocks.MOSSY_COBBLESTONE), b(Blocks.MUD_BRICKS),
                b(Blocks.PACKED_MUD), b(Blocks.MUD), b(Blocks.MOSS_BLOCK), b(Blocks.MOSS_BLOCK), b(Blocks.CRACKED_STONE_BRICKS),
                ArenaTheme.tf("mossy_etched_nagastone", Blocks.MOSSY_STONE_BRICKS)};
        int r2 = RADIUS * RADIUS;
        for (int f = -RADIUS; f <= RADIUS + 6; f++) {
            for (int s = -RADIUS; s <= RADIUS; s++) {
                int d2 = f * f + s * s;
                // The yard circle, plus the strip under the snake's head out toward town.
                boolean inYard = d2 <= r2;
                boolean underHead = f > 0 && Math.abs(s) <= 5;
                if (!inYard && !underHead) continue;
                for (int y = 1; y <= CLEAR_ABOVE; y++) {
                    if (!get(f, y, s).isAir()) set(f, y, s, Blocks.AIR.defaultBlockState());
                }
                if (!inYard) continue;
                for (int y = -1, n = 0; floorY + y > level.getMinBuildHeight() && n < MAX_FOOTING && !solid(get(f, y, s)); y--, n++) {
                    set(f, y, s, n < 1 ? t.under : t.base);
                }
                double d = Math.sqrt(d2);
                BlockState floor;
                if (d <= 2.5) floor = pick(t.plaza);
                else if (d <= 3.5) floor = t.plazaEdge;
                else if (f > 0 && Math.abs(s) <= 1) floor = pick(t.plaza); // paved way in
                else floor = pick(swamp);
                set(f, 0, s, floor);
            }
        }
    }

    private static BlockState b(Block block) {
        return block.defaultBlockState();
    }

    /** Small pools of glowing venom sunk into the floor, away from the way in. */
    private void venomPools() {
        int[][] spots = {{-6, 3}, {-5, -5}, {1, -7}, {2, 6}, {-8, 0}};
        for (int[] p : spots) {
            for (int df = 0; df <= 1; df++) {
                for (int ds = 0; ds <= 1; ds++) {
                    set(p[0] + df, -1, p[1] + ds, venomGlow);
                    set(p[0] + df, 0, p[1] + ds, venomGlass);
                }
            }
            set(p[0] + 2, 1, p[1], Blocks.MOSS_CARPET.defaultBlockState());
        }
    }

    /** Green candles on little mossy posts at the four diagonals. */
    private void candles() {
        BlockState post = ArenaTheme.tf("nagastone_pillar", Blocks.MOSSY_STONE_BRICK_WALL);
        BlockState candle = Blocks.GREEN_CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES, 4).setValue(CandleBlock.LIT, true);
        for (int sf = -1; sf <= 1; sf += 2) {
            for (int ss = -1; ss <= 1; ss += 2) {
                set(sf * 5, 1, ss * 5, post);
                set(sf * 5, 2, ss * 5, candle);
            }
        }
    }

    /**
     * A low hedge round the yard's rim like the Twilight Forest's Naga courtyard walls, open toward town.
     * The serpent's body passes through it.
     */
    private void hedgeRing() {
        BlockState hedge = ArenaTheme.tf("hedge", Blocks.OAK_LEAVES);
        for (int f = -RADIUS; f <= RADIUS; f++) {
            for (int s = -RADIUS; s <= RADIUS; s++) {
                double d = Math.sqrt(f * f + s * s);
                if (d < RADIUS - 0.5 || d > RADIUS + 0.5) continue;
                if (f > 6 && Math.abs(s) <= 5) continue; // the way in
                if (get(f, 1, s).isAir()) set(f, 1, s, hedge);
            }
        }
    }

    // ------------------------------------------------------------ serpent

    private record Node(double angle, double y, double r, double width) {}

    /** The serpent's spine, from the head end round the back to the tip of the tail. Angles in degrees, 0 = toward town. */
    static List<Node> spine() {
        List<Node> pts = new ArrayList<>();
        // Neck: rises from the ground to just under the head over the way in.
        double[][] neck = {{0, 11.0, 10.0}, {4, 10.6, 10.2}, {9, 9.4, 10.3}, {15, 7.4, 10.2}, {21, 5.0, 10}, {26, 3.2, 10}};
        for (double[] n : neck) pts.add(new Node(n[0], n[1], n[2], 1.9));
        // Body: three humps diving in and out of the yard's edge, thinning toward the tail.
        for (double a = 30; a <= 330; a += 4) {
            double y = 2.2 + 3.0 * Math.sin(3 * Math.toRadians(a - 30));
            pts.add(new Node(a, y, RING, 1.8 - 0.9 * Math.max(0, (a - 250) / 80)));
        }
        // Tail: curls up the other side of the way in.
        double[][] tail = {{336, 2.2, 10, 0.8}, {342, 3.4, 10, 0.7}, {347, 4.6, 10.1, 0.6}, {351, 5.6, 10.2, 0.5}, {354, 6.2, 10.3, 0.45}};
        for (double[] n : tail) pts.add(new Node(n[0], n[1], n[2], n[3]));
        // Densify so the swept body has no gaps.
        List<Node> dense = new ArrayList<>();
        for (int i = 0; i + 1 < pts.size(); i++) {
            Node a = pts.get(i), b = pts.get(i + 1);
            for (int k = 0; k < 12; k++) {
                double u = k / 12.0;
                dense.add(new Node(a.angle + (b.angle - a.angle) * u, a.y + (b.y - a.y) * u, a.r + (b.r - a.r) * u, a.width + (b.width - a.width) * u));
            }
        }
        return dense;
    }

    private void serpent() {
        for (Node n : spine()) {
            double f = Math.cos(Math.toRadians(n.angle)) * n.r;
            double s = Math.sin(Math.toRadians(n.angle)) * n.r;
            int reach = (int) Math.ceil(n.width) + 1;
            for (int df = -reach; df <= reach; df++) {
                for (int dy = -reach; dy <= reach; dy++) {
                    for (int ds = -reach; ds <= reach; ds++) {
                        int F = (int) Math.round(f) + df, Y = (int) Math.round(n.y) + dy, S = (int) Math.round(s) + ds;
                        if (Y < 1) continue; // dives under the yard floor
                        double d = Math.sqrt((F - f) * (F - f) + (Y - n.y) * (Y - n.y) + (S - s) * (S - s));
                        if (d > n.width) continue;
                        BlockState state = Y < n.y - 0.5 ? belly
                                : Math.floorMod(F + S + Y, 4) == 0 || Math.floorMod(F - S + Y, 4) == 0 ? stripe : scale;
                        set(F, Y, S, state);
                    }
                }
            }
        }
    }

    /** The hooded head over the way in: snout toward town, jaws open, fangs, eyes and tongue. */
    private void head() {
        box(8, 14, 12, 13, -2, 2, head);   // skull
        box(9, 15, 11, 11, -2, 2, head);   // upper jaw
        box(15, 15, 12, 12, -1, 1, head);  // snout
        box(10, 15, 8, 8, -2, 2, head);    // lower jaw, hanging open
        box(9, 11, 9, 10, -2, 2, head);    // jaw hinge
        box(8, 13, 14, 14, -1, 1, stripe); // ridge down the crown
        for (int s = -3; s <= 3; s += 6) box(8, 11, 10, 14, s, s, hood);
        for (int s = -4; s <= 4; s += 8) box(8, 10, 11, 13, s, s, hood);
        for (int s = -2; s <= 2; s += 4) set(12, 12, s, eye);
        for (int s = -2; s <= 2; s += 4) {
            set(14, 10, s, fang);
            set(14, 9, s, fang);
        }
        for (int s = -1; s <= 1; s += 2) set(13, 10, s, fang);
        set(15, 8, 0, tongue);
        set(16, 8, 0, tongue);
        set(17, 8, -1, tongue);
        set(17, 8, 1, tongue);
    }

    private void box(int f0, int f1, int y0, int y1, int s0, int s1, BlockState state) {
        for (int f = f0; f <= f1; f++) {
            for (int y = y0; y <= y1; y++) {
                for (int s = s0; s <= s1; s++) set(f, y, s, state);
            }
        }
    }

    /** The glowing stone players step on, ringed with venom light. */
    private void gateStone() {
        set(0, 0, 0, Blocks.CRYING_OBSIDIAN.defaultBlockState());
        for (int f = -2; f <= 2; f += 4) {
            for (int s = -2; s <= 2; s += 4) set(f, 0, s, venomGlow);
        }
    }
}
