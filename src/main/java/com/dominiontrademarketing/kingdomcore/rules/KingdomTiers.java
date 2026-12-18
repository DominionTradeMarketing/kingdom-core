package com.dominiontrademarketing.kingdomcore.rules;

import java.util.List;
import java.util.Map;

/**
 * Clan kingdom tiers and how big each one's land is (Draft, from the clan kingdom design doc).
 * Land is a square of cells; one cell is one chunk (16 x 16 blocks), centered on the Kingdom Heart's chunk.
 * Plain Java so it can be unit tested.
 */
public final class KingdomTiers {
    public static final List<String> NAMES = List.of("Camp", "Outpost", "Keep", "Castle", "Citadel", "Crown");
    /**
     * Cells across at each tier: 5 x 5 at Camp (80 blocks, room for the Keep and a few buildings) up to 15 x 15 at Crown.
     * Play test 2026-12-18: the old 3 x 3 Camp was too small to place anything next to the Keep.
     */
    public static final List<Integer> CELLS = List.of(5, 7, 9, 11, 13, 15);
    public static final int MAX_TIER = CELLS.size() - 1;
    public static final int CELL = 16;
    /** Kingdom land must stay this far from protected places (town, spawn, boss gates), counted at its biggest size. */
    public static final int ZONE_BUFFER = 64;
    /**
     * The band just outside the land where the kingdom's own wall ring stands (gatehouses reach 7 blocks out). The clan
     * owns and protects it too.
     */
    public static final int WALL_BAND = 8;
    /** Gap between two kingdoms' land at their biggest size: room for both wall bands and open ground between. */
    public static final int KINGDOM_GAP = 16 + 2 * WALL_BAND;

    private KingdomTiers() {}

    public static String name(int tier) {
        return NAMES.get(clamp(tier));
    }

    public static int cells(int tier) {
        return CELLS.get(clamp(tier));
    }

    /** The land a kingdom with its Heart at x z owns at this tier, lined up with chunk borders. */
    public static Area territory(String dim, int heartX, int heartZ, int tier) {
        int half = (cells(tier) - 1) / 2;
        int cx = Math.floorDiv(heartX, CELL);
        int cz = Math.floorDiv(heartZ, CELL);
        return new Area(dim, (cx - half) * CELL, (cz - half) * CELL, (cx + half) * CELL + CELL - 1, (cz + half) * CELL + CELL - 1);
    }

    /**
     * Why a Heart can't go at x z, or null if it can. Checked against the kingdom's Crown size,
     * so a kingdom can always grow to full size without running into the town or a neighbor.
     *
     * @param zones          protected places nobody can claim (town, spawn, boss gates, admin zones)
     * @param otherKingdoms  the Hearts of every other kingdom, as dimension and x z
     */
    public static String plantProblem(String dim, int heartX, int heartZ, Map<String, Area> zones, List<Area> otherKingdoms) {
        Area full = territory(dim, heartX, heartZ, MAX_TIER);
        for (Map.Entry<String, Area> z : zones.entrySet()) {
            if (full.intersects(z.getValue().grow(ZONE_BUFFER))) {
                return "Too close to " + z.getKey() + ". Kingdom land (up to " + full.width() + " blocks across) must stay "
                        + ZONE_BUFFER + " blocks away from it.";
            }
        }
        for (Area other : otherKingdoms) {
            if (full.intersects(other.grow(KINGDOM_GAP))) {
                return "Too close to another clan's kingdom.";
            }
        }
        return null;
    }

    private static int clamp(int tier) {
        return Math.max(0, Math.min(MAX_TIER, tier));
    }
}
