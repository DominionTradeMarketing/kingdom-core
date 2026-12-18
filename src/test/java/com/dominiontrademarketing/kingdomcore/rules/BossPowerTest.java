package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BossPowerTest {
    @Test
    void readyLevelsFollowTheBossPath() {
        assertEquals(10, BossPower.readyLevel(1));
        assertEquals(20, BossPower.readyLevel(3));
        assertEquals(45, BossPower.readyLevel(8));
        assertEquals(48, BossPower.readyLevel(9)); // second act
        assertEquals(60, BossPower.readyLevel(15)); // the final boss
    }

    @Test
    void powerFollowsTheStrongestButNeverDropsBelowReady() {
        assertEquals(20, BossPower.powerLevel(3, 17)); // the person's Minoshroom run: Lv 17 + Lv 10
        assertEquals(30, BossPower.powerLevel(3, 30));
        assertEquals(60, BossPower.powerLevel(3, 80));
    }

    @Test
    void minoshroomIsAFightNotTenSeconds() {
        // TF gives it 120 health; at Lv 20 that's ~11 sword hits. Now ~100.
        double health = BossPower.bossHealth("minoshroom", 3, 120, 20);
        double hits = health / BossPower.hit(20);
        assertTrue(hits >= 95 && hits <= 105, "hits " + hits);
    }

    @Test
    void everyBossTakesRoughlyTheSameNumberOfHitsAtItsReadyLevel() {
        String[] ids = {"naga", "lich", "minoshroom", "ur_ghast", "alpha_yeti", "snow_queen"};
        int[] tiers = {1, 2, 3, 6, 7, 8};
        for (int i = 0; i < ids.length; i++) {
            int ready = BossPower.readyLevel(tiers[i]);
            double hits = BossPower.bossHealth(ids[i], tiers[i], 100, ready) / BossPower.hit(ready);
            assertTrue(hits >= 70 && hits <= 105, ids[i] + " " + hits);
        }
    }

    @Test
    void overlevelledPlayersStillGetAFight() {
        double atReady = BossPower.bossHealth("naga", 1, 120, 10) / BossPower.hit(10);
        double at30 = BossPower.bossHealth("naga", 1, 120, 30) / BossPower.hit(30);
        assertEquals(atReady, at30, 0.01);
        assertTrue(BossPower.bossDamage("naga", 1, 30) > BossPower.bossDamage("naga", 1, 10));
    }

    @Test
    void theHydraKeepsItsMechanicsHealth() {
        assertEquals(360, BossPower.bossHealth("hydra", 4, 360, 25), 0.01);
        assertTrue(BossPower.bossHealth("hydra", 4, 360, 35) > 360);
        assertEquals(1.3, BossPower.bossDamage("hydra", 4, 25), 1e-9);
    }

    @Test
    void laterBossesHitHarder() {
        double last = 0;
        int[] tiers = {1, 2, 3, 5, 6, 7, 8};
        String[] ids = {"naga", "lich", "minoshroom", "knight_phantom", "ur_ghast", "alpha_yeti", "snow_queen"};
        for (int i = 0; i < ids.length; i++) {
            double d = BossPower.bossDamage(ids[i], tiers[i], BossPower.readyLevel(tiers[i]));
            assertTrue(d > last, ids[i]);
            last = d;
        }
    }

    @Test
    void hallEnemiesGrowWithThePowerLevel() {
        assertEquals(1.0, BossPower.hallHealth(10), 1e-9);
        assertTrue(BossPower.hallHealth(20) > 1.3);
        assertEquals(1.4, BossPower.hallDamage(20), 1e-9);
    }
}
