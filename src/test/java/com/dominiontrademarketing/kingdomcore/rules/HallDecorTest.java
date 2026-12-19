package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HallDecorTest {
    @Test
    void roomDecorStaysByTheSideWalls() {
        // A room from x -15 to 15: only the two columns at each wall get plants, only the wall column gets rubble.
        for (int dx = -15; dx <= 15; dx++) {
            boolean edge = dx <= -14 || dx >= 14;
            assertEquals(edge, HallDecor.nearWall(dx, -15, 15), "plants at " + dx);
            assertEquals(dx == -15 || dx == 15, HallDecor.againstWall(dx, -15, 15), "rubble at " + dx);
        }
    }

    @Test
    void arenaFightingFloorIsBare() {
        int r = 24;
        assertEquals(0, HallDecor.arenaPlantPercent(0, r));
        assertEquals(0, HallDecor.arenaPlantPercent(20 * 20, r));
        assertTrue(HallDecor.arenaPlantPercent(22 * 22, r) > 0, "thin fringe at the edge");
        assertTrue(HallDecor.arenaPlantPercent(24 * 24, r) > 0);
        assertEquals(HallDecor.OUTSIDE_PERCENT, HallDecor.arenaPlantPercent(30 * 30, r), "scenery outside unchanged");
        assertTrue(HallDecor.ARENA_FRINGE_PERCENT < 22 && HallDecor.PLANT_PERCENT < 7 && HallDecor.RUBBLE_PERCENT < 5);
        assertFalse(HallDecor.arenaPlantPercent(1, 6) > 0, "tiny arenas: center still bare");
    }
}
