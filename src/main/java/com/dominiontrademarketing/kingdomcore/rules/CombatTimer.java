package com.dominiontrademarketing.kingdomcore.rules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Remembers when each player last dealt or took damage, so "in combat" checks are simple.
 */
public final class CombatTimer {
    /** How long a player counts as in combat after the last hit, in ticks (10 seconds). */
    public static final long COMBAT_TICKS = 200;

    private final Map<UUID, Long> lastHit = new HashMap<>();

    public void mark(UUID player, long now) {
        lastHit.put(player, now);
    }

    public boolean inCombat(UUID player, long now) {
        Long last = lastHit.get(player);
        return last != null && now - last < COMBAT_TICKS;
    }

    public void forget(UUID player) {
        lastHit.remove(player);
    }
}
