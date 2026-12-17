package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Where a dungeon raid's halls sit, measured from the boss arena's center (x across, z south).
 * From the arena's south edge a corridor runs south to the boss door; then come the halls, last hall first,
 * and finally the small entry room where the party starts. Players walk north: entry room, hall 1, hall 2, ...,
 * the boss door, the corridor, the arena. Neighbouring halls share a wall with a 3 wide doorway in the middle.
 */
public final class HallLayout {
    /** Inside length (north to south) of each hall. */
    public static final int HALL_LENGTH = 24;
    /** Inside half width of a hall: the inside runs from -HALF to +HALF. */
    public static final int HALF = 9;
    /** Inside length of the entry room. */
    public static final int ENTRY_LENGTH = 9;
    /** Inside half width of the entry room and the corridor. */
    public static final int ENTRY_HALF = 4;
    public static final int CORRIDOR_HALF = 2;
    /** Doorways are 3 wide (x -1..1) and this tall. */
    public static final int DOOR_HEIGHT = 4;
    /** How far a player walks into a hall before its enemies appear. */
    public static final int TRIGGER_DEPTH = 3;
    /** How much room the arena's scenery takes beyond its edge (same as the arena builder's). */
    public static final int SCENERY = 14;

    private final int radius;
    private final int halls;

    public HallLayout(int arenaRadius, int halls) {
        if (halls < 0) throw new IllegalArgumentException("halls");
        this.radius = arenaRadius;
        this.halls = halls;
    }

    public int halls() {
        return halls;
    }

    public int arenaRadius() {
        return radius;
    }

    /** The boss door's wall (the north wall of the last hall). The corridor runs from the arena edge to here. */
    public int bossDoorZ() {
        return radius + SCENERY + 6;
    }

    /** The north wall of hall {@code i} (0 = the first hall the party fights through). Its doorway is that hall's exit. */
    public int northWall(int i) {
        return bossDoorZ() + (halls - 1 - i) * (HALL_LENGTH + 1);
    }

    /** The south wall of hall {@code i}: its entrance, shared with the hall before it (or the entry room). */
    public int southWall(int i) {
        return northWall(i) + HALL_LENGTH + 1;
    }

    /** The entry room's back (south) wall. */
    public int backWall() {
        return southWall(0) + ENTRY_LENGTH + 1;
    }

    /** Where the party arrives: near the back of the entry room, facing north. */
    public int startZ() {
        return backWall() - 3;
    }

    /** The middle of hall {@code i}, north to south. */
    public int middle(int i) {
        return northWall(i) + (HALL_LENGTH + 1) / 2;
    }

    /** Where someone who fell in hall {@code i} comes back: just inside its entrance. */
    public int checkpointZ(int i) {
        return southWall(i) - 2;
    }

    /**
     * Which hall a spot is in: 0..halls-1, {@link #ENTRY} for the entry room, {@link #CORRIDOR} for the corridor
     * (between the boss door and the arena), or {@link #OUTSIDE}.
     */
    public int hallAt(double x, double z) {
        // A doorway (the wall row) counts as part of the room south of it.
        if (halls == 0) return OUTSIDE;
        if (z >= southWall(0) + 1 && z < backWall() && Math.abs(x) < ENTRY_HALF + 1) return ENTRY;
        for (int i = 0; i < halls; i++) {
            if (z >= northWall(i) + 1 && z < southWall(i) + 1 && Math.abs(x) < HALF + 1) return i;
        }
        if (z < bossDoorZ() + 1 && z > radius - 2 && Math.abs(x) < CORRIDOR_HALF + 1) return CORRIDOR;
        return OUTSIDE;
    }

    public static final int ENTRY = -1;
    public static final int CORRIDOR = -2;
    public static final int OUTSIDE = -3;

    /** True once a player standing here has walked far enough into hall {@code i} to wake its enemies. */
    public boolean triggers(int i, double x, double z) {
        return hallAt(x, z) == i && z <= southWall(i) - TRIGGER_DEPTH;
    }

    /** True when a spot (measured from the arena center) is inside the arena's fighting circle. */
    public boolean inArena(double x, double z) {
        return x * x + z * z <= (double) radius * radius;
    }

    /** True for anywhere a dungeon raider may be: the arena, the corridor, the halls or the entry room. */
    public boolean inside(double x, double z) {
        return inArena(x, z) || hallAt(x, z) != OUTSIDE;
    }
}
