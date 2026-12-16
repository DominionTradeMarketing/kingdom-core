package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Set;

/**
 * Boss order rules. Anyone can help with any boss, but a clear only counts
 * if the player has already beaten the boss before it.
 */
public final class Progression {
    private Progression() {}

    /**
     * @param requiredBoss the boss that must be cleared first, or empty/null if none
     * @param clears the bosses this player has cleared
     */
    public static boolean clearCounts(String requiredBoss, Set<String> clears) {
        return requiredBoss == null || requiredBoss.isEmpty() || clears.contains(requiredBoss);
    }
}
