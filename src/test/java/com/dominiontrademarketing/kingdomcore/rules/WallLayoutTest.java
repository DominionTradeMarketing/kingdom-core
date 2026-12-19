package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class WallLayoutTest {
    /** Module sizes before rotation, as in the kingdom_modules files. */
    private static final Map<String, int[]> SIZES = Map.of("wall", new int[] {16, 3}, "gatehouse", new int[] {16, 7}, "tower", new int[] {7, 7});

    private static List<Area> footprints(List<WallLayout.Piece> pieces) {
        List<Area> out = new ArrayList<>();
        for (WallLayout.Piece p : pieces) {
            int[] s = SIZES.get(p.module());
            out.add(WallLayout.footprint(Area.OVERWORLD, p, s[0], s[1]));
        }
        return out;
    }

    @Test
    void ringFitsEveryTier() {
        for (int tier = 0; tier <= KingdomTiers.MAX_TIER; tier++) {
            Area land = KingdomTiers.territory(Area.OVERWORLD, 1000 + 8, -2000 + 8, tier);
            int n = KingdomTiers.cells(tier);
            List<WallLayout.Piece> pieces = WallLayout.layout(land);
            assertEquals(4 * n + 4, pieces.size(), "pieces at tier " + tier);
            assertEquals(4, pieces.stream().filter(WallLayout.Piece::gate).count());
            assertEquals(4, pieces.stream().filter(p -> p.module().equals("tower")).count());
            List<Area> fs = footprints(pieces);
            Area band = land.grow(KingdomTiers.WALL_BAND);
            for (int i = 0; i < fs.size(); i++) {
                Area f = fs.get(i);
                assertFalse(f.intersects(land), "piece on the land: " + pieces.get(i));
                assertTrue(band.contains(Area.OVERWORLD, f.minX(), f.minZ()) && band.contains(Area.OVERWORLD, f.maxX(), f.maxZ()),
                        "piece outside the wall band: " + pieces.get(i));
                for (int j = i + 1; j < fs.size(); j++) {
                    assertFalse(f.intersects(fs.get(j)), "pieces overlap: " + pieces.get(i) + " and " + pieces.get(j));
                }
            }
        }
    }

    @Test
    void ringIsClosed() {
        // every block of the wall's centre line is covered by some piece: no gaps for raiders to slip through
        Area land = KingdomTiers.territory(Area.OVERWORLD, 8, 8, 1);
        List<Area> fs = footprints(WallLayout.layout(land));
        int line = WallLayout.LINE;
        for (int x = land.minX() - line; x <= land.maxX() + line; x++) {
            for (int z : new int[] {land.minZ() - line, land.maxZ() + line}) {
                final int fx = x, fz = z;
                assertTrue(fs.stream().anyMatch(f -> f.contains(Area.OVERWORLD, fx, fz)), "gap at " + x + " " + z);
            }
        }
        for (int z = land.minZ() - line; z <= land.maxZ() + line; z++) {
            for (int x : new int[] {land.minX() - line, land.maxX() + line}) {
                final int fx = x, fz = z;
                assertTrue(fs.stream().anyMatch(f -> f.contains(Area.OVERWORLD, fx, fz)), "gap at " + x + " " + z);
            }
        }
    }

    @Test
    void gatesSitInGatehousesFacingOut() {
        Area land = KingdomTiers.territory(Area.OVERWORLD, 8, 8, 2);
        List<WallLayout.Piece> pieces = WallLayout.layout(land);
        List<Area> fs = footprints(pieces);
        List<int[]> gates = WallLayout.gates(land);
        List<Area> plots = WallLayout.gatePlots(land);
        assertEquals(4, gates.size());
        for (int i = 0; i < 4; i++) {
            int[] g = gates.get(i);
            boolean inGatehouse = false;
            for (int k = 0; k < pieces.size(); k++) if (pieces.get(k).gate() && fs.get(k).contains(Area.OVERWORLD, g[0], g[1])) inGatehouse = true;
            assertTrue(inGatehouse, "gate " + i + " not in a gatehouse");
            // out leaves the land, in lands on that side's gate plot
            assertFalse(land.contains(Area.OVERWORLD, g[0] + g[2] * 6, g[1] + g[3] * 6));
            assertTrue(plots.get(i).contains(Area.OVERWORLD, g[0] - g[2] * 6, g[1] - g[3] * 6), "gate " + i + " doesn't open onto its plot");
        }
    }

    @Test
    void wallsGetStrongerEverySecondTier() {
        assertEquals(1, WallLayout.level(0));
        assertEquals(1, WallLayout.level(1));
        assertEquals(2, WallLayout.level(2));
        assertEquals(2, WallLayout.level(3));
        assertEquals(3, WallLayout.level(4));
        assertEquals(3, WallLayout.level(5));
    }

    @Test
    void kingdomsKeepTheirWallBandsApart() {
        assertTrue(KingdomTiers.KINGDOM_GAP >= 2 * KingdomTiers.WALL_BAND + 16);
    }

    @Test
    void heightsAreEvenedOutByRaisingOnly() {
        // four wall pieces in a row along x, on ground that drops 8 blocks in the middle
        List<Area> spots = List.of(new Area(Area.OVERWORLD, 0, 0, 15, 2), new Area(Area.OVERWORLD, 16, 0, 31, 2),
                new Area(Area.OVERWORLD, 32, 0, 47, 2), new Area(Area.OVERWORLD, 48, 0, 63, 2));
        int[] y = WallLayout.level(new int[] {70, 62, 63, 70}, spots, 3);
        assertEquals(70, y[0]);
        assertEquals(67, y[1]);
        assertEquals(67, y[2]);
        assertEquals(70, y[3]);
        // gentle ground is left alone
        int[] same = WallLayout.level(new int[] {70, 68, 66, 64}, spots, 3);
        assertEquals(68, same[1]);
        assertEquals(64, same[3]);
        // pieces that don't touch don't pull each other up
        List<Area> apart = List.of(new Area(Area.OVERWORLD, 0, 0, 15, 2), new Area(Area.OVERWORLD, 40, 0, 55, 2));
        assertEquals(60, WallLayout.level(new int[] {80, 60}, apart, 3)[1]);
    }

    @Test
    void noPieceIsRaisedOnStilts() {
        // live 2026-12-19: a ring chained up from one high piece hung in the air; a piece rises at most maxRaise
        List<Area> spots = List.of(new Area(Area.OVERWORLD, 0, 0, 15, 2), new Area(Area.OVERWORLD, 16, 0, 31, 2),
                new Area(Area.OVERWORLD, 32, 0, 47, 2));
        int[] y = WallLayout.level(new int[] {90, 64, 64}, spots, 3, 5);
        assertEquals(90, y[0]);
        assertEquals(69, y[1]);
        assertEquals(66, y[2]);
    }
}
