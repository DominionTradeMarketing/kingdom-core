package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CooldownsTest {
    @Test
    void abilityIsReadyUntilUsedThenWaitsForCooldown() {
        Cooldowns c = new Cooldowns();
        assertTrue(c.tryUse("cleave", 100, 120));
        assertFalse(c.tryUse("cleave", 150, 120));
        assertEquals(70, c.remaining("cleave", 150));
        assertTrue(c.tryUse("cleave", 220, 120));
    }

    @Test
    void abilitiesCoolDownSeparately() {
        Cooldowns c = new Cooldowns();
        c.tryUse("charge", 0, 160);
        assertTrue(c.isReady("rage", 1));
    }

    @Test
    void secondsRoundUp() {
        assertEquals(1, Cooldowns.ticksToSeconds(1));
        assertEquals(3, Cooldowns.ticksToSeconds(60));
        assertEquals(0, Cooldowns.ticksToSeconds(0));
    }
}
