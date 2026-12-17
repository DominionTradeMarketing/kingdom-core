package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Enemy tiers by distance from the middle of town (Draft ring sizes, tuned in play testing).
 * Tier 1 enemies start just past the town's no-monster margin (walls about 150 out, plus 150 blocks, PR 72);
 * tier 5 only far out. Plain Java so it can be unit tested.
 */
public final class EnemyRings {
    /** Blocks from the town centre where each tier starts. Index is the tier (index 0 unused). */
    private static final int[] START = {0, 300, 600, 1000, 1700, 2600};

    private EnemyRings() {}

    public static int start(int tier) {
        return START[clamp(tier)];
    }

    /** The highest tier that may spawn this far from town (0 inside the safe zone). */
    public static int tierAt(double distance) {
        int tier = 0;
        for (int t = 1; t < START.length; t++) {
            if (distance >= START[t]) tier = t;
        }
        return tier;
    }

    /** True if an enemy of {@code tier} may spawn this far from town. */
    public static boolean allowed(int tier, double distance) {
        return distance >= start(tier);
    }

    public static double distance(int x, int z, int centerX, int centerZ) {
        double dx = x - centerX, dz = z - centerZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static int clamp(int tier) {
        return Math.max(1, Math.min(START.length - 1, tier));
    }
}
