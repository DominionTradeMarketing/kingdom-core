package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Where loose decor (plants, fallen stone) may go in dungeon rooms and arenas. The floor players fight on stays clear
 * (person 2026-12-18: "there's a lot of random shit that's on the floor in dungeons"): decor hugs the side walls of
 * rooms, and in a boss arena only a thin fringe at the edge gets any.
 */
public final class HallDecor {
    /** Chance (percent) of a plant on a free block within two blocks of a room's side wall. Was 7% on the whole floor. */
    public static final int PLANT_PERCENT = 6;
    /** Chance (percent) of fallen stone on a free block right against a side wall. Was 5% two blocks deep. */
    public static final int RUBBLE_PERCENT = 4;
    /** How wide (blocks) the fringe inside an arena's edge is where a few plants may grow. */
    public static final int ARENA_FRINGE = 4;
    /** Chance (percent) of a plant in that fringe. Was 22% on the whole arena floor. */
    public static final int ARENA_FRINGE_PERCENT = 10;
    /** Chance (percent) of a plant outside the arena (scenery behind the walls). Unchanged. */
    public static final int OUTSIDE_PERCENT = 45;

    private HallDecor() {}

    /** True for the two block columns nearest each side wall of a room spanning x0..x1. */
    public static boolean nearWall(int dx, int x0, int x1) {
        return dx - x0 < 2 || x1 - dx < 2;
    }

    /** True only for the column right against a side wall. */
    public static boolean againstWall(int dx, int x0, int x1) {
        return dx == x0 || dx == x1;
    }

    /** Plant chance at squared distance {@code d2} from an arena's center, for an arena of {@code radius}. */
    public static int arenaPlantPercent(int d2, int radius) {
        if (d2 > radius * radius) return OUTSIDE_PERCENT;
        int inner = Math.max(0, radius - ARENA_FRINGE);
        return d2 > inner * inner ? ARENA_FRINGE_PERCENT : 0;
    }
}
