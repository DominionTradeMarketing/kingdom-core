package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Shape of the land between the town's flat ground and the wild around it. Plain math, unit tested.
 * The play test found a flat strip along the wall and then straight terraces running parallel to it; real
 * slopes don't follow straight lines, so the distance from the wall is bent by smooth noise and the width of
 * the slope changes along the wall.
 */
public final class BlendShape {
    /** Farthest the reshaped land reaches from the town's edge. */
    public static final int RING = 64;
    private static final double MIN_WIDTH = 22, MAX_WIDTH = 40;
    /**
     * Play test 2026-12-17: where the wild land is much higher than the town, a 22-40 block slope down to the
     * wall read as a deep trench along it. The slope gets this much wider per block of height difference
     * (past the first 6), up to {@link #MAX_SLOPE} so it still ends inside the ring.
     */
    private static final double WIDTH_PER_BLOCK = 1.5;
    private static final double MAX_SLOPE = RING - 8;

    private BlendShape() {}

    public static long hash(int x, int z, int seed) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ seed * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return h;
    }

    private static double lattice(int x, int z, int seed) {
        return ((hash(x, z, seed) >>> 11) & 0xFFFFF) / (double) 0xFFFFF * 2 - 1;
    }

    /** Smooth value noise in [-1, 1]. */
    public static double noise(double x, double z, double scale, int seed) {
        double fx = x / scale, fz = z / scale;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = lattice(ix, iz, seed) + (lattice(ix + 1, iz, seed) - lattice(ix, iz, seed)) * tx;
        double b = lattice(ix, iz + 1, seed) + (lattice(ix + 1, iz + 1, seed) - lattice(ix, iz + 1, seed)) * tx;
        return a + (b - a) * tz;
    }

    /**
     * Height the land should have at x z, {@code d} blocks from the town's edge, between the town's ground and
     * the natural height there. Right at the wall it is the town's ground; by the outer edge of the slope it
     * is the natural land again.
     */
    public static int target(int x, int z, double d, int ground, int natural) {
        if (d <= 0) return ground;
        // the slope's outline wanders: no straight terraces along the wall (less wobble right at the wall)
        double wobble = 6 * (0.7 * noise(x, z, 23, 5) + 0.3 * noise(x, z, 9, 6)) * Math.min(1, d / 10);
        double width = MIN_WIDTH + (MAX_WIDTH - MIN_WIDTH) * (0.5 + 0.5 * noise(x, z, 41, 7));
        width = Math.min(MAX_SLOPE, width + WIDTH_PER_BLOCK * Math.max(0, Math.abs(natural - ground) - 6));
        double t = Math.max(0, Math.min(1, (d + wobble - 1) / width));
        t = t * t * (3 - 2 * t);
        return (int) Math.round(ground + (natural - ground) * t);
    }
}
