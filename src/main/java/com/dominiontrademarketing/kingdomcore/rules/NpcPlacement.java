package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Whether "place missing town NPCs" should spawn an NPC at its spot. Entities in a chunk load a moment after the
 * chunk's blocks, so an NPC that is there can look missing; the saved record of where each role's NPC stands
 * counts as "there" too. Plain math, unit tested.
 */
public final class NpcPlacement {
    /** How far (blocks) a recorded NPC may be from its spot and still count as standing there. */
    public static final int NEAR = 3;

    private NpcPlacement() {}

    /**
     * @param seen       an NPC with this role was found near the spot
     * @param registered where the saved record says this role's NPC stands ({x, y, z}), or null if none
     * @param wanted     the spot ({x, y, z})
     */
    public static boolean needsSpawn(boolean seen, int[] registered, int[] wanted) {
        if (seen) return false;
        if (registered == null) return true;
        long dx = registered[0] - wanted[0], dy = registered[1] - wanted[1], dz = registered[2] - wanted[2];
        return dx * dx + dy * dy + dz * dz > (long) NEAR * NEAR;
    }
}
