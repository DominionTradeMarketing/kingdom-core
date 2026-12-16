package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class LandTest {
    private static final String OW = Area.OVERWORLD;

    @Test
    void campIsThreeByThreeChunksAroundTheHeart() {
        Area a = KingdomTiers.territory(OW, 5, 5, 0);
        assertEquals(new Area(OW, -16, -16, 31, 31), a);
        assertEquals(48, a.width());
    }

    @Test
    void negativeCoordinatesLineUpWithChunks() {
        // x -1 is in chunk -1 (blocks -16..-1)
        Area a = KingdomTiers.territory(OW, -1, -17, 0);
        assertEquals(new Area(OW, -32, -48, 15, -1), a);
    }

    @Test
    void crownIsThirteenCells() {
        assertEquals(13 * 16, KingdomTiers.territory(OW, 0, 0, KingdomTiers.MAX_TIER).width());
        assertEquals("Crown", KingdomTiers.name(99));
    }

    @Test
    void areaContainsOnlyItsDimension() {
        Area a = Area.box(OW, 10, 10, -10, -10);
        assertTrue(a.contains(OW, 0, 0));
        assertTrue(a.contains(OW, -10, 10));
        assertFalse(a.contains(OW, 11, 0));
        assertFalse(a.contains("minecraft:the_nether", 0, 0));
    }

    @Test
    void heartCannotGoNearTown() {
        Map<String, Area> zones = new LinkedHashMap<>();
        zones.put("town", Area.box(OW, -1382, -1286, -1083, -987));
        // town center
        assertNotNull(KingdomTiers.plantProblem(OW, -1232, -1136, zones, List.of()));
        // just outside the town edge: still too close once the kingdom is full size
        assertNotNull(KingdomTiers.plantProblem(OW, -1000, -1136, zones, List.of()));
        // far away is fine
        assertNull(KingdomTiers.plantProblem(OW, -500, -1136, zones, List.of()));
        // other dimensions don't clash
        assertNull(KingdomTiers.plantProblem("minecraft:the_nether", -1232, -1136, zones, List.of()));
    }

    @Test
    void kingdomsCannotOverlap() {
        Area other = KingdomTiers.territory(OW, 0, 0, KingdomTiers.MAX_TIER);
        assertNotNull(KingdomTiers.plantProblem(OW, 150, 0, Map.of(), List.of(other)));
        assertNull(KingdomTiers.plantProblem(OW, 400, 0, Map.of(), List.of(other)));
    }
}
