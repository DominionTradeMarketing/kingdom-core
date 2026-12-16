package com.dominiontrademarketing.kingdomcore.rules;

/**
 * A rectangle of land in one dimension, from bedrock to sky. Corners are inclusive block coordinates.
 * Plain Java so the land rules can be unit tested without Minecraft.
 */
public record Area(String dim, int minX, int minZ, int maxX, int maxZ) {
    public static final String OVERWORLD = "minecraft:overworld";

    /** Any two corners, in any order. */
    public static Area box(String dim, int x1, int z1, int x2, int z2) {
        return new Area(dim, Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
    }

    /** A square reaching {@code radius} blocks out from x z in every direction. */
    public static Area around(String dim, int x, int z, int radius) {
        return new Area(dim, x - radius, z - radius, x + radius, z + radius);
    }

    public boolean contains(String dimension, int x, int z) {
        return dim.equals(dimension) && x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    public boolean intersects(Area o) {
        return dim.equals(o.dim) && minX <= o.maxX && o.minX <= maxX && minZ <= o.maxZ && o.minZ <= maxZ;
    }

    /** The same area made bigger by {@code by} blocks on every side. */
    public Area grow(int by) {
        return new Area(dim, minX - by, minZ - by, maxX + by, maxZ + by);
    }

    public int width() {
        return maxX - minX + 1;
    }

    public int depth() {
        return maxZ - minZ + 1;
    }

    public String describe() {
        return minX + " " + minZ + " to " + maxX + " " + maxZ + " (" + width() + "x" + depth() + ")";
    }
}
