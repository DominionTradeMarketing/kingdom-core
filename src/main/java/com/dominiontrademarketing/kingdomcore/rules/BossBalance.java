package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Map;

/**
 * Balance pass for the eight gate bosses (fix #17, Draft numbers). Twilight Forest bosses keep the health and hits
 * they were made with, but our players get stronger every chapter: +2% damage and a heart every 5 levels, gear
 * weapons +10% a tier, armor up to 20 points plus toughness. Without this the last bosses fall faster and hit softer
 * than the Naga. Each boss gets a health and a damage multiplier so a player at its ready level (Lv 5 x chapter + 5),
 * in the gear tier of that chapter, needs about the same number of hits, and takes about the same share of their
 * health per hit, as at the Naga.
 *
 * <p>The table (warrior, weapon hits to kill one boss alone, before party scaling):
 * <pre>
 * boss            ready  gear  hit dmg  TF health  hits   x health  hits after   x damage
 * naga            Lv 10  T2     7.9      120       15     1.0       15           1.0
 * lich            Lv 15  T3     9.4      100       11     1.3       14           1.1
 * minoshroom      Lv 20  T4    11.2      120       11     1.4       15           1.2
 * hydra           Lv 25  T5    13.2      360       27     1.0       27 (heads)   1.3
 * knight_phantom  Lv 30  T6    15.5      35 x 6    14     1.1       15           1.4
 * ur_ghast        Lv 35  T7    18.1      250       14     1.1       15           1.5
 * alpha_yeti      Lv 40  T8    21.1      200       9.5    1.6       15           1.6
 * snow_queen      Lv 45  T9    24.5      350       14     1.1       16           1.7
 * </pre>
 * Damage rises with the player's extra hearts (Lv 45 = 9 more) and armor, so a late boss still hurts. Plain Java so
 * it can be unit tested.
 */
public final class BossBalance {
    private BossBalance() {}

    /** {health multiplier, damage multiplier} per gate boss (dungeon id). */
    private static final Map<String, double[]> TABLE = Map.of(
            "naga", new double[] {1.0, 1.0},
            "lich", new double[] {1.3, 1.1},
            "minoshroom", new double[] {1.4, 1.2},
            "hydra", new double[] {1.0, 1.3},
            "knight_phantom", new double[] {1.1, 1.4},
            "ur_ghast", new double[] {1.1, 1.5},
            "alpha_yeti", new double[] {1.6, 1.6},
            "snow_queen", new double[] {1.1, 1.7});

    /** Health multiplier for a gate boss (1 for anything else). */
    public static double health(String dungeonId) {
        double[] row = TABLE.get(dungeonId);
        return row == null ? 1.0 : row[0];
    }

    /** Multiplier for the damage a gate boss (or its projectiles) deals to players (1 for anything else). */
    public static double damage(String dungeonId) {
        double[] row = TABLE.get(dungeonId);
        return row == null ? 1.0 : row[1];
    }

    public static Map<String, double[]> table() {
        return TABLE;
    }
}
