package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EnemyPowerTest {
    @Test
    void powerFollowsTheNearestPlayerInsideTheRingBand() {
        assertEquals(5, EnemyPower.powerLevel(1, 0), "nobody near = ring level");
        assertEquals(17, EnemyPower.powerLevel(1, 17), "Lv 17 in ring 1 meets Lv 17 enemies");
        assertEquals(17, EnemyPower.powerLevel(1, 40), "ring 1 never goes past ring + 12");
        assertEquals(1, EnemyPower.powerLevel(1, 1), "a new player meets weak enemies");
        assertEquals(26, EnemyPower.powerLevel(4, 5), "a low player far out still meets far-ring enemies");
        assertEquals(52, EnemyPower.powerLevel(5, 60));
    }

    @Test
    void commonEnemiesTakeAFewHitsAtTheirLevel() {
        // Road Bandit, 20 health: was 2 hits at Lv 17.
        for (int lv : new int[] {5, 17, 30, 50}) {
            double hits = EnemyPower.hitsToKill(20, lv);
            assertTrue(hits >= 3.5 && hits <= 5, "bandit at Lv " + lv + ": " + hits);
        }
        // Mossback Troll, 60 health: a heavy, about 12 hits.
        double troll = EnemyPower.hitsToKill(60, 17);
        assertTrue(troll >= 10 && troll <= 14, "troll: " + troll);
    }

    @Test
    void healthAndDamageGrowWithLevel() {
        assertTrue(EnemyPower.healthMultiplier(30) > EnemyPower.healthMultiplier(17));
        assertEquals(1.0, EnemyPower.damageMultiplier(1), 1e-9);
        assertEquals(1.53, EnemyPower.damageMultiplier(17), 1e-9);
        assertTrue(EnemyPower.damageMultiplier(40) > 2.0);
    }

    @Test
    void xpGrowsLessThanHealth() {
        double mult = EnemyPower.healthMultiplier(17);
        double xp = EnemyPower.xpHealth(20, mult);
        assertTrue(xp > 20 && xp < 20 * mult);
        assertEquals(20, EnemyPower.xpHealth(20, 0.8), 1e-9);
    }
}
