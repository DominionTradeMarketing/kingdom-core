package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class BossBalanceTest {
    private static final List<String> ORDER = List.of("naga", "lich", "minoshroom", "hydra", "knight_phantom", "ur_ghast", "alpha_yeti", "snow_queen");

    @Test
    void everyGateBossIsListed() {
        for (String boss : ORDER) assertTrue(BossBalance.table().containsKey(boss), boss);
        assertEquals(ORDER.size(), BossBalance.table().size());
    }

    @Test
    void bossesNeverGetWeaker() {
        for (String boss : ORDER) {
            assertTrue(BossBalance.health(boss) >= 1.0, boss);
            assertTrue(BossBalance.damage(boss) >= 1.0, boss);
        }
        assertEquals(1.0, BossBalance.health("not_a_boss"));
        assertEquals(1.0, BossBalance.damage("not_a_boss"));
    }

    @Test
    void laterBossesHitHarder() {
        for (int i = 1; i < ORDER.size(); i++) {
            assertTrue(BossBalance.damage(ORDER.get(i)) > BossBalance.damage(ORDER.get(i - 1)), ORDER.get(i));
        }
    }

    /** Hits to kill at the ready level and chapter gear stay in one band (the table in BossBalance). */
    @Test
    void hitsToKillStayInABand() {
        double[] hit = {7.9, 9.4, 11.2, 13.2, 15.5, 18.1, 21.1, 24.5};
        double[] tfHealth = {120, 100, 120, 360, 210, 250, 200, 350};
        for (int i = 0; i < ORDER.size(); i++) {
            if (ORDER.get(i).equals("hydra")) continue; // three heads, fought in parts
            double hits = tfHealth[i] * BossBalance.health(ORDER.get(i)) / hit[i];
            assertTrue(hits >= 13 && hits <= 17, ORDER.get(i) + " hits=" + hits);
        }
    }
}
