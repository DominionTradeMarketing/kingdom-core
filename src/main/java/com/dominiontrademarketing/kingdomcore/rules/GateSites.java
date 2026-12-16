package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Math for boss gate sites around the town. Bearings are compass degrees: 0 is north (-Z), 90 is east (+X).
 * Pure Java so it can be unit tested.
 */
public final class GateSites {
    private static final String[] POINTS = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};

    private GateSites() {}

    /** The point {@code distance} blocks from (x, z) along a compass bearing. Returns {x, z}. */
    public static int[] target(int x, int z, int distance, double bearing) {
        double r = Math.toRadians(bearing);
        return new int[] {
                (int) Math.round(x + Math.sin(r) * distance),
                (int) Math.round(z - Math.cos(r) * distance)};
    }

    /** Compass bearing from (fromX, fromZ) to (toX, toZ), 0 to 360. */
    public static double bearing(int fromX, int fromZ, int toX, int toZ) {
        double b = Math.toDegrees(Math.atan2(toX - fromX, -(toZ - fromZ)));
        return b < 0 ? b + 360 : b;
    }

    /** "north-east" and so on. */
    public static String compass(double bearing) {
        int i = (int) Math.round(((bearing % 360) + 360) % 360 / 45.0) % 8;
        return POINTS[i];
    }

    public static int distance(int fromX, int fromZ, int toX, int toZ) {
        return (int) Math.round(Math.hypot(toX - fromX, toZ - fromZ));
    }

    /** "about 1,200 blocks north-west of town". Rounded to 50 blocks. */
    public static String describe(int townX, int townZ, int x, int z) {
        int d = distance(townX, townZ, x, z);
        if (d < 40) return "in town";
        int rounded = Math.max(50, Math.round(d / 50f) * 50);
        return "about " + String.format(java.util.Locale.ROOT, "%,d", rounded) + " blocks " + compass(bearing(townX, townZ, x, z)) + " of town";
    }
}
