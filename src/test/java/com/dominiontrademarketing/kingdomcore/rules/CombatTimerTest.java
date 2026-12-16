package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class CombatTimerTest {
    @Test
    void inCombatForTenSecondsAfterAHit() {
        CombatTimer t = new CombatTimer();
        UUID p = UUID.randomUUID();
        assertFalse(t.inCombat(p, 0));
        t.mark(p, 1000);
        assertTrue(t.inCombat(p, 1000 + CombatTimer.COMBAT_TICKS - 1));
        assertFalse(t.inCombat(p, 1000 + CombatTimer.COMBAT_TICKS));
    }
}
