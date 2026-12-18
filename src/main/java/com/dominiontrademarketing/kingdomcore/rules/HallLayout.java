package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Where a dungeon raid's rooms sit, measured from the boss arena's center (x across, z south).
 * From the arena's south edge a tunnel runs south to the boss door (the last room's exit). South of that come the
 * rooms, last room first, then the entry room where the party starts. Players walk north: entry, room 1, room 2, ...,
 * the boss door, the tunnel, the arena. Rooms sit off to either side of each other (a new spread every run), joined by
 * short dog-leg passages, so the way turns instead of running in a straight line.
 * <p>
 * Every room is roofed and walled; a doorway (3 wide, 4 tall) in a room's north wall is its exit, closed with bars
 * until the room is cleared. A doorway counts as part of the room south of it.
 */
public final class HallLayout {
    /** Room shapes: inside half width, inside length (north to south) and inside height. */
    public enum Kind {
        ENTRY(6, 11, 7),
        HALL(12, 27, 9),
        GREAT_HALL(16, 39, 14),
        PIT(14, 29, 12),
        AMBUSH(4, 41, 7),
        FLOODED(13, 31, 10),
        GUARDIAN(14, 33, 12);

        public final int half;
        public final int length;
        public final int height;

        Kind(int half, int length, int height) {
            this.half = half;
            this.length = length;
            this.height = height;
        }
    }

    /** A room or passage: inside blocks x0..x1, z0..z1 (inclusive), {@code height} blocks of air above the floor. */
    public record Rect(int x0, int z0, int x1, int z1, int height) {
        public boolean contains(double x, double z) {
            return x >= x0 && x < x1 + 1 && z >= z0 && z < z1 + 1;
        }

        public int cx() {
            return (x0 + x1) / 2;
        }

        public int cz() {
            return (z0 + z1) / 2;
        }
    }

    /** Inside rows of passage between two rooms (between their walls). */
    public static final int GAP = 7;
    public static final int PASSAGE_HEIGHT = 5;
    public static final int DOOR_HEIGHT = 4;
    public static final int TUNNEL_HALF = 2;
    /** How far a player walks into a room before it wakes (ambush rooms wait until you're halfway). */
    public static final int TRIGGER_DEPTH = 3;
    /** How much room the arena's scenery takes beyond its edge (same as the arena builder's). */
    public static final int SCENERY = 14;
    /** Most a room's middle is moved to the side. */
    public static final int MAX_SHIFT = 12;

    public static final int ENTRY = -1;
    /** The tunnel between the boss door and the arena. */
    public static final int TUNNEL = -2;
    /** A passage between two rooms. */
    public static final int PASSAGE = -3;
    public static final int OUTSIDE = -4;

    private final int radius;
    private final List<Kind> kinds;
    private final List<Rect> rooms = new ArrayList<>();
    private final Rect entry;
    private final Rect tunnel;
    private final List<Rect> passages = new ArrayList<>();

    /**
     * @param kinds the rooms in the order they're fought
     * @param shifts how far each room's middle sits east (+) or west (-) of the line; the last room is always centered
     */
    public HallLayout(int arenaRadius, List<Kind> kinds, int[] shifts) {
        this.radius = arenaRadius;
        this.kinds = List.copyOf(kinds);
        int n = kinds.size();
        Rect[] built = new Rect[n];
        int z0 = bossDoorZ(arenaRadius) + 1;
        for (int i = n - 1; i >= 0; i--) {
            Kind k = kinds.get(i);
            int c = i == n - 1 ? 0 : clampShift(shifts.length > i ? shifts[i] : 0);
            built[i] = new Rect(c - k.half, z0, c + k.half, z0 + k.length - 1, k.height);
            z0 = built[i].z1() + 2 + GAP;
        }
        for (Rect r : built) rooms.add(r);
        int ec = n == 0 ? 0 : built[0].cx();
        Kind e = Kind.ENTRY;
        entry = new Rect(ec - e.half, z0, ec + e.half, z0 + e.length - 1, e.height);
        // Stops short of the boss door's wall row: the 3 wide doorway cuts that wall, not the wider tunnel.
        tunnel = new Rect(-TUNNEL_HALF, arenaRadius - 1, TUNNEL_HALF, (n == 0 ? z0 : built[n - 1].z0()) - 2, PASSAGE_HEIGHT);
        for (int i = 0; i + 1 < n; i++) link(built[i], built[i + 1]);
        if (n > 0) link(entry, built[0]);
    }

    private static int clampShift(int s) {
        return Math.max(-MAX_SHIFT, Math.min(MAX_SHIFT, s));
    }

    /** Random sideways shifts for a run, alternating sides so the way zig-zags. */
    public static int[] randomShifts(int rooms, Random random) {
        int[] out = new int[rooms];
        int side = random.nextBoolean() ? 1 : -1;
        for (int i = 0; i < rooms; i++) {
            out[i] = side * (5 + random.nextInt(MAX_SHIFT - 4));
            side = -side;
        }
        return out;
    }

    /** A dog-leg passage from the north wall of {@code south} to the south wall of {@code north}, both door rows included. */
    private void link(Rect south, Rect north) {
        int cs = south.cx();
        int cn = north.cx();
        int top = north.z1() + 1;   // the north room's south wall row (its open entrance)
        int bottom = south.z0() - 1; // the south room's north wall row (its barred exit)
        int mid = (top + bottom) / 2;
        passages.add(new Rect(cs - 1, mid - 1, cs + 1, bottom, PASSAGE_HEIGHT));
        passages.add(new Rect(Math.min(cs, cn) - 1, mid - 1, Math.max(cs, cn) + 1, mid + 1, PASSAGE_HEIGHT));
        passages.add(new Rect(cn - 1, top, cn + 1, mid + 1, PASSAGE_HEIGHT));
    }

    public static int bossDoorZ(int arenaRadius) {
        return arenaRadius + SCENERY + 6;
    }

    public int bossDoorZ() {
        return bossDoorZ(radius);
    }

    public int arenaRadius() {
        return radius;
    }

    public int rooms() {
        return rooms.size();
    }

    public Kind kind(int i) {
        return kinds.get(i);
    }

    public Rect room(int i) {
        return rooms.get(i);
    }

    public Rect entry() {
        return entry;
    }

    public Rect tunnel() {
        return tunnel;
    }

    public List<Rect> passages() {
        return passages;
    }

    /** Every room, the entry, the passages and the tunnel. */
    public List<Rect> all() {
        List<Rect> out = new ArrayList<>(rooms);
        out.add(entry);
        out.addAll(passages);
        out.add(tunnel);
        return out;
    }

    /** The exit doorway's row (z) of room {@code i}, centered on the room. */
    public int exitZ(int i) {
        return rooms.get(i).z0() - 1;
    }

    /** The entrance doorway's row (z) of room {@code i}. */
    public int entranceZ(int i) {
        return rooms.get(i).z1() + 1;
    }

    /** Where the party arrives: near the back of the entry room, facing north. */
    public int startX() {
        return entry.cx();
    }

    public int startZ() {
        return entry.z1() - 2;
    }

    /** Where someone who fell in room {@code i} comes back: just inside its entrance. */
    public int[] checkpoint(int i) {
        Rect r = rooms.get(i);
        return new int[] {r.cx(), r.z1() - 1};
    }

    /** Which part a spot is in: a room 0..rooms-1, {@link #ENTRY}, {@link #PASSAGE}, {@link #TUNNEL} or {@link #OUTSIDE}. */
    public int hallAt(double x, double z) {
        for (int i = 0; i < rooms.size(); i++) {
            Rect r = rooms.get(i);
            // The exit doorway (north wall row) counts as part of the room.
            if (x >= r.x0() && x < r.x1() + 1 && z >= r.z0() - 1 && z < r.z1() + 1) {
                if (z >= r.z0() || Math.abs(x - (r.cx() + 0.5)) < 2) return i;
            }
        }
        if (entry.contains(x, z) || (z >= entry.z0() - 1 && z < entry.z0() && Math.abs(x - (entry.cx() + 0.5)) < 2)) return ENTRY;
        for (Rect p : passages) if (p.contains(x, z)) return PASSAGE;
        if (tunnel.contains(x, z)) return TUNNEL;
        return OUTSIDE;
    }

    /** True once a player standing here has walked far enough into room {@code i} to wake it. */
    public boolean triggers(int i, double x, double z) {
        if (hallAt(x, z) != i) return false;
        Rect r = rooms.get(i);
        int depth = kinds.get(i) == Kind.AMBUSH ? r.z1() - r.z0() + 1 >> 1 : TRIGGER_DEPTH;
        return z <= r.z1() + 1 - depth;
    }

    /** True when a spot (measured from the arena center) is inside the arena's fighting circle. */
    public boolean inArena(double x, double z) {
        return x * x + z * z <= (double) radius * radius;
    }

    /** True for anywhere a raider may be: the arena, the tunnel, the rooms, passages or entry. */
    public boolean inside(double x, double z) {
        return inArena(x, z) || hallAt(x, z) != OUTSIDE;
    }

    /** The farthest south any part reaches (the entry room's back wall). */
    public int backWall() {
        return entry.z1() + 1;
    }

    /** The biggest a raid can ever get (for clearing a shared slot): every room the longest and widest kind. */
    public static int maxBackWall(int arenaRadius, int rooms) {
        int longest = 0;
        for (Kind k : Kind.values()) longest = Math.max(longest, k.length);
        return bossDoorZ(arenaRadius) + 1 + rooms * (longest + 2 + GAP) + Kind.ENTRY.length + 1;
    }

    public static int maxHalfWidth() {
        int widest = 0;
        for (Kind k : Kind.values()) widest = Math.max(widest, k.half);
        return MAX_SHIFT + widest + 2;
    }
}
