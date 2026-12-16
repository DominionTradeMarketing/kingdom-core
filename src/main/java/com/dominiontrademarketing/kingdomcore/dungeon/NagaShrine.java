package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.EndRodBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Naga's gate, built to the person's Gemini concept (project file enemies/concept, "Naga shrine"): a mossy
 * stone plaza ringed by swamp water, glowing venom pools either side of the way in, green candles on mossy posts
 * and stumps, a few ruined pillars, and an obsidian portal frame round the gate stone. A giant serpent coils
 * round the plaza in three arching humps you can walk under, and rears up on the right as you come in: sandstone
 * belly, green scales with lime diamonds, jaws wide open over the plaza with white fangs, a glowing throat and a
 * forked red tongue. About 25 blocks across, inside the gate's 16-block protected zone.
 *
 * <p>Coordinates here are local: {@code f} runs out of the shrine toward town, {@code s} to its side
 * (clockwise of {@code f}, so it is the left hand of a player walking in).
 */
final class NagaShrine {
    static final int RADIUS = 12;
    private static final int CLEAR_RADIUS = 15;
    private static final int CLEAR_ABOVE = 20;
    private static final int MAX_FOOTING = 24;
    private static final double RING = 10;
    /** The head: back of the skull at f=HF, centred on s=HS (the right hand of a player walking in). */
    static final int HF = 3, HS = -7;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final int cx, floorY, cz;
    private final Direction out, side;
    private final RandomSource random;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private final BlockState scale = b(Blocks.GREEN_TERRACOTTA);
    private final BlockState diamond = b(Blocks.LIME_TERRACOTTA);
    private final BlockState glow = b(Blocks.VERDANT_FROGLIGHT);
    private final BlockState belly = b(Blocks.SMOOTH_SANDSTONE);
    private final BlockState head = b(Blocks.GREEN_CONCRETE);
    private final BlockState mouth = b(Blocks.RED_NETHER_BRICKS);
    private final BlockState eye = b(Blocks.OCHRE_FROGLIGHT);
    private final BlockState fangDown = Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.DOWN);
    private final BlockState fangUp = Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.UP);
    private final BlockState tongue = b(Blocks.RED_CONCRETE);
    private final BlockState candle = Blocks.GREEN_CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES, 3).setValue(CandleBlock.LIT, true);

    private NagaShrine(ServerLevel level, int x, int floorY, int z, double bearingToTown) {
        this.level = level;
        this.cx = x;
        this.floorY = floorY;
        this.cz = z;
        double r = Math.toRadians(bearingToTown);
        this.out = Direction.getNearest(Math.sin(r), 0, -Math.cos(r)); // east is +x, north is -z
        this.side = out.getClockWise();
        this.random = RandomSource.create(BlockPos.asLong(x, floorY, z));
    }

    static BlockPos build(ServerLevel level, int x, int floorY, int z, double bearingToTown) {
        NagaShrine b = new NagaShrine(level, x, floorY, z, bearingToTown);
        b.plaza();
        b.venomPools();
        b.candles();
        b.ruins();
        b.portal();
        b.serpent();
        b.head();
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

    private static BlockState b(Block block) {
        return block.defaultBlockState();
    }

    private boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !s.is(BlockTags.LEAVES) && s.isSolid();
    }

    // ------------------------------------------------------------ plaza

    /** Mossy stone plaza, a ring of swamp water with lily pads, and a stone rim that keeps the water in. */
    private void plaza() {
        BlockState[] stone = {
                b(Blocks.MOSSY_STONE_BRICKS), b(Blocks.MOSSY_STONE_BRICKS), b(Blocks.STONE_BRICKS), b(Blocks.CRACKED_STONE_BRICKS),
                b(Blocks.MOSSY_COBBLESTONE), b(Blocks.COBBLESTONE), ArenaTheme.tf("mossy_etched_nagastone", Blocks.MOSSY_STONE_BRICKS)};
        for (int f = -CLEAR_RADIUS; f <= CLEAR_RADIUS; f++) {
            for (int s = -CLEAR_RADIUS; s <= CLEAR_RADIUS; s++) {
                double d = Math.sqrt(f * f + s * s);
                if (d > CLEAR_RADIUS + 0.5) continue;
                for (int y = 1; y <= CLEAR_ABOVE; y++) {
                    if (!get(f, y, s).isAir()) set(f, y, s, Blocks.AIR.defaultBlockState());
                }
                if (d > RADIUS + 0.5) continue;
                for (int y = -1, n = 0; floorY + y > level.getMinBuildHeight() && n < MAX_FOOTING && !solid(get(f, y, s)); y--, n++) {
                    set(f, y, s, b(n < 2 ? Blocks.MUD_BRICKS : Blocks.STONE));
                }
                boolean path = f > 0 && Math.abs(s) <= 1;
                if (d > RADIUS - 0.7) {
                    set(f, 0, s, b(Blocks.MOSSY_STONE_BRICKS));
                } else if (d > 8.5 && !path) {
                    set(f, -1, s, b(Blocks.MUD));
                    set(f, 0, s, b(Blocks.WATER));
                    if (random.nextFloat() < 0.15f) set(f, 1, s, b(Blocks.LILY_PAD));
                } else {
                    set(f, 0, s, stone[random.nextInt(stone.length)]);
                }
            }
        }
    }

    /** Four square pools of glowing venom, two each side of the way in. */
    private void venomPools() {
        int[][] pools = {{2, 4, 2, 4}, {2, 4, -4, -2}, {-5, -3, 2, 4}, {-5, -3, -4, -2}};
        for (int[] p : pools) {
            for (int f = p[0]; f <= p[1]; f++) {
                for (int s = p[2]; s <= p[3]; s++) {
                    set(f, -1, s, glow);
                    set(f, 0, s, b(Blocks.LIME_STAINED_GLASS));
                }
            }
        }
    }

    /** Green candles on mossy posts lining the way in, and on old stumps round the plaza. */
    private void candles() {
        for (int f = 3; f <= 9; f += 3) {
            for (int s = -2; s <= 2; s += 4) {
                set(f, 1, s, b(Blocks.MOSSY_STONE_BRICKS));
                set(f, 2, s, candle);
            }
        }
        int[][] stumps = {{-1, 5}, {-1, -5}, {5, 5}, {5, -5}, {-6, 0}};
        for (int[] p : stumps) {
            set(p[0], 1, p[1], b(Blocks.SPRUCE_LOG));
            set(p[0], 2, p[1], candle);
        }
    }

    /** Broken mossy pillars on the left as you walk in. */
    private void ruins() {
        int[][] pillars = {{1, 7, 4}, {-3, 7, 3}, {-6, 5, 2}};
        for (int[] p : pillars) {
            for (int y = 1; y <= p[2]; y++) set(p[0], y, p[1], b(y % 2 == 0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.MOSSY_STONE_BRICKS));
            set(p[0], p[2] + 1, p[1], b(Blocks.MOSSY_STONE_BRICK_SLAB));
        }
    }

    /** The obsidian portal frame standing round the gate stone, laced with crying obsidian. */
    private void portal() {
        BlockState obsidian = b(Blocks.OBSIDIAN), crying = b(Blocks.CRYING_OBSIDIAN);
        for (int s = -2; s <= 2; s += 4) {
            for (int y = 1; y <= 6; y++) set(0, y, s, y % 2 == 0 ? crying : obsidian);
        }
        for (int s = -2; s <= 2; s++) set(0, 7, s, s == 0 ? crying : obsidian);
        set(0, 0, 0, crying);
    }

    // ------------------------------------------------------------ serpent

    record Node(double f, double y, double s, double width, boolean neck) {}

    private static double[] ring(double angle) {
        return new double[] {Math.cos(Math.toRadians(angle)) * RING, -Math.sin(Math.toRadians(angle)) * RING};
    }

    /** The serpent's spine, from the head down the neck, round the plaza in three humps, to the tip of the tail. */
    static List<Node> spine() {
        List<Node> pts = new ArrayList<>();
        // Neck: rears up from the ring at the front right to the back of the head.
        double[][] neck = {{3.4, 13.0, -7.0}, {3.8, 10.0, -7.5}, {4.3, 7.0, -8.0}, {4.8, 4.0, -8.4}, {5.0, 1.5, -8.66}};
        for (double[] n : neck) pts.add(new Node(n[0], n[1], n[2], 2.0, true));
        // Body: round the back in three arches high enough to walk under, diving into the swamp between them.
        for (double a = 60; a <= 330; a += 3) {
            double[] fs = ring(a);
            double w = 1.9 - 0.9 * Math.max(0, (a - 270) / 60);
            pts.add(new Node(fs[0], 1.5 + 4.0 * Math.sin(Math.toRadians(4 * (a - 60))), fs[1], w, false));
        }
        // Tail: lies along the front left, flicking up beside the way in.
        double[][] tail = {{334, 1.8, 0.9}, {338, 2.4, 0.8}, {342, 3.0, 0.65}, {345, 3.3, 0.5}};
        for (double[] t : tail) {
            double[] fs = ring(t[0]);
            pts.add(new Node(fs[0], t[1], fs[1], t[2], false));
        }
        List<Node> dense = new ArrayList<>();
        for (int i = 0; i + 1 < pts.size(); i++) {
            Node a = pts.get(i), b = pts.get(i + 1);
            for (int k = 0; k < 8; k++) {
                double u = k / 8.0;
                dense.add(new Node(a.f + (b.f - a.f) * u, a.y + (b.y - a.y) * u, a.s + (b.s - a.s) * u, a.width + (b.width - a.width) * u, a.neck));
            }
        }
        dense.add(pts.get(pts.size() - 1));
        return dense;
    }

    /** Green scales with a lattice of lime diamonds whose centres glow. */
    private BlockState scaleAt(int f, int y, int s) {
        int a = Math.floorMod(f + y, 6);
        int b = Math.floorMod(s + y + 3 * (Math.floorDiv(f + y, 6) & 1), 6);
        int m = Math.abs(a - 3) + Math.abs(b - 3);
        return m == 0 ? glow : m == 1 ? diamond : scale;
    }

    private void serpent() {
        for (Node n : spine()) {
            int reach = (int) Math.ceil(n.width) + 1;
            for (int df = -reach; df <= reach; df++) {
                for (int dy = -reach; dy <= reach; dy++) {
                    for (int ds = -reach; ds <= reach; ds++) {
                        int F = (int) Math.round(n.f) + df, Y = (int) Math.round(n.y) + dy, S = (int) Math.round(n.s) + ds;
                        if (Y < 1) continue; // dives under the swamp
                        double d = Math.sqrt((F - n.f) * (F - n.f) + (Y - n.y) * (Y - n.y) + (S - n.s) * (S - n.s));
                        if (d > n.width) continue;
                        // The neck shows its belly to players walking in; the humps show it underneath.
                        boolean bellySide = n.neck ? F > n.f + 0.5 : Y < n.y - 0.5;
                        set(F, Y, S, bellySide ? belly : scaleAt(F, Y, S));
                    }
                }
            }
        }
    }

    /** Local head coordinates: h runs from the back of the skull to the snout, w across it. */
    private void hset(int h, int y, int w, BlockState state) {
        set(HF + h, y, HS + w, state);
    }

    private void hbox(int h0, int h1, int y0, int y1, int w0, int w1, BlockState state) {
        for (int h = h0; h <= h1; h++) {
            for (int y = y0; y <= y1; y++) {
                for (int w = w0; w <= w1; w++) hset(h, y, w, state);
            }
        }
    }

    /** The head, reared high over the plaza and facing players walking in: jaws open, fangs, glowing throat, tongue. */
    private void head() {
        hbox(0, 4, 14, 17, -2, 2, head);   // skull
        hbox(5, 7, 15, 16, -2, 2, head);   // snout
        hbox(8, 8, 15, 15, -1, 1, head);   // snout tip
        hbox(5, 7, 14, 14, -2, 2, mouth);  // palate
        hbox(8, 8, 14, 14, -1, 1, mouth);
        hbox(0, 2, 10, 13, -2, 2, head);   // back of the jaws
        hbox(2, 2, 12, 13, -1, 1, glow);   // glowing throat
        hbox(3, 7, 10, 10, -2, 2, belly);  // lower jaw, pale underneath
        hbox(3, 7, 11, 11, -2, 2, mouth);  // inside of the lower jaw
        hbox(0, 4, 18, 18, 0, 0, diamond); // crown ridge
        for (int w = -3; w <= 3; w += 6) hbox(0, 1, 14, 16, w, w, diamond); // brow fins
        int[][] crown = {{1, 17, 0}, {3, 17, -1}, {3, 17, 1}, {5, 16, 0}};
        for (int[] c : crown) hset(c[0], c[1], c[2], diamond);
        for (int w = -2; w <= 2; w += 4) hset(3, 16, w, eye);
        for (int w = -1; w <= 1; w += 2) {     // the two big fangs
            hset(7, 13, w, fangDown);
            hset(7, 12, w, fangDown);
        }
        for (int h = 4; h <= 6; h += 2) {      // upper teeth
            for (int w = -2; w <= 2; w += 4) hset(h, 13, w, fangDown);
        }
        for (int h = 3; h <= 5; h += 2) {      // lower teeth
            for (int w = -2; w <= 2; w += 4) hset(h, 12, w, fangUp);
        }
        for (int h = 3; h <= 8; h++) hset(h, 12, 0, tongue); // tongue, lolling out and forking
        hset(9, 11, 0, tongue);
        hset(9, 10, 0, tongue);
        hset(10, 9, 0, tongue);
        hset(10, 8, -1, tongue);
        hset(10, 8, 1, tongue);
    }
}
