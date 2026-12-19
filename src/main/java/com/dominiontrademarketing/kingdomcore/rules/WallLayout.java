package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a kingdom's own wall ring goes around its land (plain Java, unit tested).
 *
 * <p>The ring runs just outside the land, in the {@link KingdomTiers#WALL_BAND}: the wall's centre line is 4 blocks
 * out, so a 2-block lane stays open between the walls and the outermost plots. Each side has one 16-block wall piece per
 * cell, except the middle cell, which gets a gatehouse (so the gate opens onto the middle plot of that side). A tower
 * stands on each corner with its door facing in. Pieces face outwards (their front, local +z, is the outside).
 */
public final class WallLayout {
    private WallLayout() {}

    /** How far the wall's centre line runs outside the land. */
    public static final int LINE = 4;

    /** One piece of the ring: module id, min corner x z of its (rotated) footprint, rotation, and which side (N E S W, or corner). */
    public record Piece(String module, int x, int z, int rot, char side) {
        public boolean gate() {
            return module.equals("gatehouse");
        }
    }

    /** The wall level at a kingdom tier: palisade at Camp and Outpost, stone at Keep and Castle, tall walls after. */
    public static int level(int tier) {
        return Math.max(1, Math.min(3, tier / 2 + 1));
    }

    /** Every piece of the ring around land (a square of whole cells, an odd number across). */
    public static List<Piece> layout(Area land) {
        int cell = KingdomTiers.CELL;
        int n = (land.maxX() - land.minX() + 1) / cell;
        int mid = n / 2;
        int minX = land.minX(), minZ = land.minZ(), maxX = land.maxX(), maxZ = land.maxZ();
        List<Piece> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean g = i == mid;
            String id = g ? "gatehouse" : "wall";
            // wall pieces are 3 deep and gatehouses 7 deep, both centred on the line LINE blocks out
            int half = g ? 3 : 1;
            int along = cell * i;
            out.add(new Piece(id, minX + along, minZ - LINE - half, 2, 'N'));
            out.add(new Piece(id, minX + along, maxZ + LINE - half, 0, 'S'));
            out.add(new Piece(id, minX - LINE - half, minZ + along, 1, 'W'));
            out.add(new Piece(id, maxX + LINE - half, minZ + along, 3, 'E'));
        }
        int t = LINE + 3;
        out.add(new Piece("tower", minX - t, minZ - t, 0, 'C'));
        out.add(new Piece("tower", maxX + 1, minZ - t, 0, 'C'));
        out.add(new Piece("tower", minX - t, maxZ + 1, 2, 'C'));
        out.add(new Piece("tower", maxX + 1, maxZ + 1, 2, 'C'));
        return out;
    }

    /** The footprint of a piece, given the module's size (16x3 wall, 16x7 gatehouse, 7x7 tower) before rotation. */
    public static Area footprint(String dim, Piece p, int sizeX, int sizeZ) {
        int w = ModuleShape.width(sizeX, sizeZ, p.rot());
        int d = ModuleShape.depth(sizeX, sizeZ, p.rot());
        return new Area(dim, p.x(), p.z(), p.x() + w - 1, p.z() + d - 1);
    }

    /**
     * Evens out the heights of the ring's pieces: a piece more than {@code step} blocks below one it touches is raised
     * to within a step of it. Pieces are only ever raised (their foundations reach down), never sunk into a hill.
     *
     * @param ground each piece's own ground height
     * @param spots  each piece's footprint (pieces whose footprints touch are neighbours)
     */
    public static int[] level(int[] ground, List<Area> spots, int step) {
        return level(ground, spots, step, 10_000); // no limit (MAX_VALUE would overflow ground + maxRaise)
    }

    /** The same, but no piece is raised more than {@code maxRaise} above its own ground (no wall on stilts). */
    public static int[] level(int[] ground, List<Area> spots, int step, int maxRaise) {
        int n = ground.length;
        int[] y = ground.clone();
        boolean[][] touch = new boolean[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) touch[i][j] = i != j && spots.get(i).grow(1).intersects(spots.get(j));
        for (int pass = 0; pass < n; pass++) {
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    if (touch[i][j] && y[i] < y[j] - step && y[i] < ground[i] + maxRaise) {
                        y[i] = Math.min(y[j] - step, ground[i] + maxRaise);
                        changed = true;
                    }
                }
            }
            if (!changed) break;
        }
        return y;
    }

    /**
     * The plot just inside each gate: buildings can't go there, so the road from the gate always gets in.
     * Order N E S W.
     */
    public static List<Area> gatePlots(Area land) {
        int cell = KingdomTiers.CELL;
        int n = (land.maxX() - land.minX() + 1) / cell;
        int mid = n / 2;
        String dim = land.dim();
        int mx = land.minX() + cell * mid;
        int mz = land.minZ() + cell * mid;
        return List.of(
                new Area(dim, mx, land.minZ(), mx + cell - 1, land.minZ() + cell - 1),
                new Area(dim, land.maxX() - cell + 1, mz, land.maxX(), mz + cell - 1),
                new Area(dim, mx, land.maxZ() - cell + 1, mx + cell - 1, land.maxZ()),
                new Area(dim, land.minX(), mz, land.minX() + cell - 1, mz + cell - 1));
    }

    /**
     * Each gate's middle at ground level as x z, with the way out: {x, z, outX, outZ}. The opening is the middle of the
     * side's middle cell; outX/outZ point away from the land. Order N E S W.
     */
    public static List<int[]> gates(Area land) {
        int cell = KingdomTiers.CELL;
        int n = (land.maxX() - land.minX() + 1) / cell;
        int mid = n / 2;
        int cx = land.minX() + cell * mid + cell / 2 - 1;
        int cz = land.minZ() + cell * mid + cell / 2 - 1;
        return List.of(
                new int[] {cx, land.minZ() - LINE, 0, -1},
                new int[] {land.maxX() + LINE, cz, 1, 0},
                new int[] {cx, land.maxZ() + LINE, 0, 1},
                new int[] {land.minX() - LINE, cz, -1, 0});
    }
}
