package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class NpcPlacementTest {
    private static final int[] SPOT = {-1170, 67, -1090};

    @Test
    void seenNpcIsKept() {
        assertFalse(NpcPlacement.needsSpawn(true, null, SPOT));
    }

    @Test
    void recordedNpcAtItsSpotIsNotSpawnedAgainWhenItsChunkHasNotLoadedYet() {
        // the live bug: every "town npcs" run spawned a new copy, then removed the old one when it loaded
        assertFalse(NpcPlacement.needsSpawn(false, new int[] {-1170, 67, -1090}, SPOT));
        assertFalse(NpcPlacement.needsSpawn(false, new int[] {-1169, 67, -1088}, SPOT));
    }

    @Test
    void missingOrMovedNpcIsSpawned() {
        assertTrue(NpcPlacement.needsSpawn(false, null, SPOT));
        assertTrue(NpcPlacement.needsSpawn(false, new int[] {-1232, 64, -1006}, SPOT));
    }
}
