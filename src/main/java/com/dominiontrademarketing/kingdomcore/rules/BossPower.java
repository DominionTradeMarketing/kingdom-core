package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Map;

/**
 * How strong a dungeon's boss and hall enemies are (Draft numbers, person 2026-12-18 after the Minoshroom raid at
 * Lv 17 + Lv 10: "felt so easy, the bigger enemies never touched me, the Minoshroom died so quickly").
 *
 * <p>Twilight Forest bosses were made for vanilla players: the Minoshroom has 120 health, gone in about 15 of our
 * sword hits (10 seconds with Better Combat). Comparable RPG bosses (WoW 5-player dungeon bosses, Diablo IV dungeon
 * bosses, Wynncraft and Hypixel dungeon bosses) last about 1.5 to 3 minutes and win by mechanics (telegraphs,
 * phases, adds) while their hits still hurt. So each gate boss gets enough health for about {@link #hits} sword
 * hits from one player at its ready level, plus party scaling on top (+60% per extra player, DungeonManager).
 *
 * <p><b>Power level</b> = the strongest fighter's level, never below the dungeon's ready level (Lv 5 x tier + 5,
 * as on the boss path). Like level scaling in ESO, GW2 or Diablo IV: going back to the Minoshroom at Lv 30 is still
 * a fight, and a low friend tagging along isn't punished (the boss follows the strongest, not the sum).
 *
 * <p>A warrior's sword hit at level L is about 7.9 x 1.033^(L - 10) (Lv 10 tier 2 gear 7.9, Lv 45 tier 9 gear 24.5;
 * +2% a level and +10% a gear tier). Plain Java so it can be unit tested.
 */
public final class BossPower {
    private BossPower() {}

    public static final int MAX_LEVEL = 60;

    /** Sword hits one player at the ready level needs to kill the boss (each knight, for the six Knight Phantoms). */
    private static final Map<String, Integer> HITS = Map.of(
            "naga", 90,
            "lich", 75,
            "minoshroom", 100,
            "knight_phantom", 18,
            "ur_ghast", 75,
            "alpha_yeti", 100,
            "snow_queen", 90);

    /** Bosses whose health already works through mechanics: they only grow with the level gap. */
    private static final Map<String, Double> DAMAGE_OVERRIDE = Map.of(
            // HydraFight's sweep and charge were tuned assuming x1.3.
            "hydra", 1.3);

    /**
     * The dungeon's ready level: Lv 5 x tier + 5 up to the Snow Queen (Naga Lv 10 ... Snow Queen Lv 45), then
     * 30 + 2 x tier for the second act (tier 9 Lv 48 ... tier 15, the final boss, Lv 60).
     */
    public static int readyLevel(int tier) {
        int t = Math.max(1, tier);
        return t <= 8 ? 5 * t + 5 : 30 + 2 * t;
    }

    /** The level the boss and enemies fight at: the strongest fighter, never below ready, at most {@link #MAX_LEVEL}. */
    public static int powerLevel(int tier, int strongestFighter) {
        return Math.min(MAX_LEVEL, Math.max(readyLevel(tier), strongestFighter));
    }

    /** A warrior's sword hit at a level, in its matching gear. */
    public static double hit(int level) {
        return 7.9 * Math.pow(1.033, level - 10);
    }

    /** How many sword hits a boss is built for (0 = keep its own health, scaled by the level gap only). */
    public static int hits(String dungeonId) {
        return HITS.getOrDefault(dungeonId, 0);
    }

    /** The boss's max health at a power level, for one player (party scaling comes after). Never below its own. */
    public static double bossHealth(String dungeonId, int tier, double ownHealth, int power) {
        int hits = hits(dungeonId);
        double gap = hit(power) / hit(readyLevel(tier));
        if (hits <= 0) return ownHealth * gap;
        return Math.max(ownHealth, hits * hit(power));
    }

    /**
     * Multiplier on everything the boss deals to players (melee, projectiles, its own moves): x1.2 for the Naga,
     * +0.15 a tier (x2.25 for the Snow Queen), +3% for each level the power is over ready, since a stronger player
     * also has more hearts and armor.
     */
    public static double bossDamage(String dungeonId, int tier, int power) {
        double base = DAMAGE_OVERRIDE.getOrDefault(dungeonId, 1.2 + 0.15 * (Math.max(1, tier) - 1));
        return base * (1 + 0.03 * Math.max(0, power - readyLevel(tier)));
    }

    /** Hall enemies' health: they were made for about Lv 10, so they grow like a player's hit. */
    public static double hallHealth(int power) {
        return Math.max(1.0, hit(power) / hit(10));
    }

    /** Hall enemies' damage: +4% a level over 10. */
    public static double hallDamage(int power) {
        return 1 + 0.04 * Math.max(0, power - 10);
    }
}
