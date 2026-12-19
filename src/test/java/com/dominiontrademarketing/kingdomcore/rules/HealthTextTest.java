package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HealthTextTest {
    @Test
    void neverReadsOverMax() {
        // the Cleric in the party frame: max 60.4 sent as-is, health rounded to the nearest half
        assertEquals("60 / 60", HealthText.of(60.5, 60.4));
        assertEquals("60 / 60", HealthText.of(64, 60));
        assertEquals("28 / 28", HealthText.of(28, 28));
    }

    @Test
    void roundsHealthUpSoAliveIsNeverZero() {
        assertEquals("1 / 20", HealthText.of(0.2, 20));
        assertEquals("13 / 20", HealthText.of(12.5, 20));
        assertEquals("0 / 20", HealthText.of(0, 20));
    }

    @Test
    void fillStaysInTheBar() {
        assertEquals(1f, HealthText.fill(61, 60));
        assertEquals(0f, HealthText.fill(-3, 60));
        assertEquals(0.5f, HealthText.fill(30, 60));
    }
}
