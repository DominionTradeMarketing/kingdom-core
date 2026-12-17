package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EnemyRingsTest {
    @Test
    void townIsSafe() {
        assertEquals(0, EnemyRings.tierAt(0));
        assertEquals(0, EnemyRings.tierAt(150));
        assertFalse(EnemyRings.allowed(1, 150));
    }

    @Test
    void tiersGrowWithDistance() {
        assertEquals(0, EnemyRings.tierAt(250));
        assertEquals(1, EnemyRings.tierAt(300));
        assertEquals(2, EnemyRings.tierAt(600));
        assertEquals(3, EnemyRings.tierAt(1200));
        assertEquals(4, EnemyRings.tierAt(2000));
        assertEquals(5, EnemyRings.tierAt(10_000));
    }

    @Test
    void lowTiersStillSpawnFarOut() {
        assertTrue(EnemyRings.allowed(1, 5000));
        assertTrue(EnemyRings.allowed(4, 1700));
        assertFalse(EnemyRings.allowed(4, 1699));
    }

    @Test
    void distanceFromTown() {
        assertEquals(500, EnemyRings.distance(-1232 + 300, -1136 + 400, -1232, -1136), 1e-9);
    }
}
