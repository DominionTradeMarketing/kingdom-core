package com.dominiontrademarketing.kingdomcore.rules;

/**
 * How tough world enemies are, and how they take turns in a fight (Draft numbers, person 2026-12-18: "the enemy AI is
 * really bad", "balance the enemies too", and earlier "everything is too easy to kill, even with tier 1 gear at Lv 17").
 *
 * <p>World enemies had fixed health (12 to 90), so a Lv 17 player killed most in 2 to 5 hits. Now each enemy fights at a
 * <b>power level</b>: the level of the nearest player when it spawns, kept inside its ring's band (ESO / GW2 / Diablo IV
 * style level scaling: going back to the first ring is still a fight, and a low player who wanders far out still meets
 * far-ring enemies). Health grows like a player's hit (same model as {@code BossPower.hit}), damage +4% a level.
 * A plain common enemy (20 health) takes about 4 to 5 sword hits at its power level; a troll about 12.
 *
 * <p>Plain Java so it can be unit tested.
 */
public final class EnemyPower {
    private EnemyPower() {}

    /** The level each ring's enemies are made for (index = ring tier, 0 = town margin). */
    private static final int[] RING_LEVEL = {3, 5, 12, 20, 30, 40};
    /** How far below a ring's level its enemies can drop for a low player. */
    public static final int BELOW = 4;
    /** How far above a ring's level its enemies can rise for a high player. */
    public static final int ABOVE = 12;
    public static final int MAX_LEVEL = 60;

    /** Extra health on top of the level curve (world enemies were built a bit thin). */
    public static final double HEALTH_BASE = 1.6;
    /** Damage at Lv 10, and per level after. */
    public static final double DAMAGE_BASE = 1.25;
    public static final double DAMAGE_PER_LEVEL = 0.04;

    /** Melee enemies swinging at one target at the same time; the rest circle and wait (attack tokens). */
    public static final int ATTACKERS_PER_TARGET = 2;

    public static int ringLevel(int tier) {
        return RING_LEVEL[Math.max(0, Math.min(RING_LEVEL.length - 1, tier))];
    }

    /**
     * The level an enemy fights at.
     * @param nearestPlayerLevel the nearest player's level, or 0 if nobody is near
     */
    public static int powerLevel(int tier, int nearestPlayerLevel) {
        int ring = ringLevel(tier);
        if (nearestPlayerLevel <= 0) return ring;
        int low = Math.max(1, ring - BELOW);
        int high = Math.min(MAX_LEVEL, ring + ABOVE);
        return Math.max(low, Math.min(high, nearestPlayerLevel));
    }

    /** A warrior's sword hit at a level, in matching gear (same curve as BossPower.hit). */
    public static double hit(int level) {
        return 7.9 * Math.pow(1.033, level - 10);
    }

    /** Max health multiplier at a power level. */
    public static double healthMultiplier(int power) {
        return HEALTH_BASE * hit(power) / hit(10);
    }

    /** Damage multiplier at a power level: never below x1. */
    public static double damageMultiplier(int power) {
        return Math.max(1.0, DAMAGE_BASE + DAMAGE_PER_LEVEL * (power - 10));
    }

    /**
     * The health used for kill XP: tougher enemies give a bit more, but not in full, so XP per minute stays about the
     * same as before (kills take longer, each pays more).
     */
    public static double xpHealth(double baseHealth, double healthMultiplier) {
        return baseHealth * Math.pow(Math.max(1.0, healthMultiplier), 0.75);
    }

    /** Sword hits a player at {@code level} needs for an enemy with {@code baseHealth} at that power. */
    public static double hitsToKill(double baseHealth, int level) {
        return baseHealth * healthMultiplier(level) / hit(level);
    }
}
