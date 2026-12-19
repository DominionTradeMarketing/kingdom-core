package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Makes a kingdom read as one town instead of buildings dropped on grass (play test 2026-12-18: "I just placed some
 * buildings down and it doesn't go together at all").
 *
 * <ul>
 * <li><b>Roads</b>: main streets run from the Keep's door out through every gate, and every building's door gets a
 * road to the nearest street, like the lanes villagers wear in Foundation or the streets buildings hang off in Manor
 * Lords. Three wide (the theme's path down the middle, its road edge either side), lamp posts along them. They follow
 * the ground, go round buildings and never touch players' own blocks. The network is worked out again from scratch
 * after anything is built, moved or knocked down, and only the differences are laid.</li>
 * <li><b>Ground</b>: around each new plot the land slopes gently down (or up) to the plot over 4 blocks, so plots stop
 * sitting on cliffs and ledges (once per building, natural ground only).</li>
 * </ul>
 */
public final class KingdomRoads {
    private KingdomRoads() {}

    static final byte CENTER = 1, EDGE = 2, POST = 3, LAMP = 4;
    /** Roads may run this far past the land: through the lane inside the walls, the gates and a little beyond. */
    static final int REACH = KingdomTiers.WALL_BAND + 4;
    static final int LAMP_EVERY = 9;
    static final int BLEND = 4;

    private static final Set<String> DIRTY = new HashSet<>();
    private static boolean started;

    public static void markDirty(Clan clan) {
        DIRTY.add(clan.id);
    }

    public static void reset() {
        DIRTY.clear();
        started = false;
    }

    /**
     * Every few seconds, while the builders are free: blends the ground round one new building, or re-lays one clan's
     * roads when something changed (every clan once after a restart). Returns true if it queued work.
     */
    public static boolean tick(MinecraftServer server) {
        if (ModuleBuilder.busy()) return false;
        ServerLevel level = server.overworld();
        KingdomData data = KingdomData.get(server);
        if (!started) {
            started = true;
            for (Clan c : data.clans().values()) DIRTY.add(c.id);
        }
        for (Clan clan : data.clans().values()) {
            if (clan.heart == null || !Area.OVERWORLD.equals(clan.heartDim) || clan.firstOf("keep") == null) continue;
            for (Clan.PlacedModule m : clan.modules) {
                if (m.blended || m.blueprint == 0) continue;
                ModuleDefinition def = Definitions.modules().get(m.module);
                if (def == null || def.snap() != ModuleDefinition.Snap.CELL) {
                    m.blended = true;
                    continue;
                }
                Area f = Planner.footprint(m, def, clan.heartDim).grow(BLEND);
                if (!level.hasChunksAt(f.minX(), f.minZ(), f.maxX(), f.maxZ())) continue;
                m.blended = true;
                data.setDirty();
                List<ModuleBuilder.Op> ops = blendOps(level, clan, m, def);
                DIRTY.add(clan.id);
                if (!ops.isEmpty()) {
                    ModuleBuilder.queue(level, ops, null);
                    return true;
                }
            }
            // the ground at each gate of the wall ring, once the ring stands
            for (Clan.PlacedModule m : clan.walls) {
                if (m.blended || m.blueprint == 0) continue;
                ModuleDefinition def = Definitions.modules().get(m.module);
                if (def == null || !m.module.equals("gatehouse")) {
                    m.blended = true;
                    continue;
                }
                Area f = Planner.footprint(m, def, clan.heartDim).grow(BLEND);
                if (!level.hasChunksAt(f.minX(), f.minZ(), f.maxX(), f.maxZ())) continue;
                m.blended = true;
                data.setDirty();
                List<ModuleBuilder.Op> ops = blendGateOps(level, clan, m, def);
                DIRTY.add(clan.id);
                if (!ops.isEmpty()) {
                    ModuleBuilder.queue(level, ops, null);
                    return true;
                }
            }
            if (!DIRTY.contains(clan.id)) continue;
            Area area = clan.territory().grow(REACH);
            if (!level.hasChunksAt(area.minX(), area.minZ(), area.maxX(), area.maxZ())) continue;
            DIRTY.remove(clan.id);
            List<ModuleBuilder.Op> ops = update(level, clan);
            if (!ops.isEmpty()) {
                ModuleBuilder.queue(level, ops, null);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ the road network

    /** What the last road update managed, for the boot check's log. */
    static String lastReport = "";

    /** Works out the clan's road network, records it, and returns the block changes from the old one to it. */
    static List<ModuleBuilder.Op> update(ServerLevel level, Clan clan) {
        Clan.PlacedModule keep = clan.firstOf("keep");
        ThemeDefinition theme = keep == null ? null : Definitions.themes().get(keep.theme);
        if (theme == null) return List.of();
        Grid g = new Grid(level, clan);
        Map<Long, Byte> want = new LinkedHashMap<>();
        int[] keepDoor = g.doorFront(keep);
        int trunks = 0, doors = 0, joined = 0, goalsOpen = 0;
        if (keepDoor != null) {
            List<List<Integer>> paths = new ArrayList<>();
            // main streets: the Keep out through each gate, and a few blocks past it
            for (int[] gate : KingdomWalls.gates(clan)) {
                int gx = gate[0] + gate[2] * 5, gz = gate[1] + gate[3] * 5;
                int gi = g.index(gx, gz);
                if (gi >= 0 && g.open[gi]) goalsOpen++;
                List<Integer> p = g.route(g.index(keepDoor[0], keepDoor[1]), g.index(gx, gz));
                if (p != null) {
                    paths.add(g.mark(p));
                    trunks++;
                }
            }
            // every other building with a door: to the nearest street (closest to the Keep first)
            List<Clan.PlacedModule> others = new ArrayList<>();
            for (Clan.PlacedModule m : clan.modules) if (m != keep) others.add(m);
            others.sort((a, b) -> Double.compare(a.origin.distSqr(keep.origin), b.origin.distSqr(keep.origin)));
            if (paths.isEmpty()) g.net[g.index(keepDoor[0], keepDoor[1])] = true;
            for (Clan.PlacedModule m : others) {
                int[] d = g.doorFront(m);
                if (d == null) continue;
                doors++;
                List<Integer> p = g.route(g.index(d[0], d[1]), -1);
                if (p != null) {
                    paths.add(g.mark(p));
                    joined++;
                }
            }
            g.lay(paths, want);
        }
        lastReport = "keep door " + (keepDoor == null ? "blocked" : keepDoor[0] + " " + keepDoor[1]) + ", " + trunks + " of "
                + KingdomWalls.gates(clan).size() + " gates (" + goalsOpen + " ends open, reach " + (keepDoor == null ? 0 : g.reach(g.index(keepDoor[0], keepDoor[1])))
                + " of " + g.w * g.d + " columns), " + joined + " of " + doors + " other doors";
        List<ModuleBuilder.Op> ops = diff(level, clan, theme, want);
        if (!ops.isEmpty()) KingdomCore.LOGGER.info("Clan {}: laying roads ({} road blocks, {} changes)", clan.name, want.size(), ops.size());
        clan.roads.clear();
        clan.roads.putAll(want);
        KingdomData.get(level.getServer()).setDirty();
        return ops;
    }

    /** The block a road entry lays in a theme. */
    static BlockState block(ThemeDefinition theme, byte kind) {
        return switch (kind) {
            case CENTER -> ModuleBlocks.state(theme, "PATH", 0);
            case EDGE -> ModuleBlocks.state(theme, "ROAD_EDGE", 0);
            case POST -> ModuleBlocks.state(theme, "FENCE", 0);
            default -> ModuleBlocks.state(theme, "LIGHT", 0);
        };
    }

    /** True if s is what a road entry of this kind lays in any theme (so it is still ours to take back). */
    static boolean ours(BlockState s, byte kind) {
        for (ThemeDefinition t : Definitions.themes().values()) if (s.getBlock() == block(t, kind).getBlock()) return true;
        return false;
    }

    static List<ModuleBuilder.Op> diff(ServerLevel level, Clan clan, ThemeDefinition theme, Map<Long, Byte> want) {
        List<ModuleBuilder.Op> restore = new ArrayList<>();
        for (Map.Entry<Long, Byte> e : clan.roads.entrySet()) {
            Byte now = want.get(e.getKey());
            if (now != null && now.equals(e.getValue())) continue;
            BlockPos p = BlockPos.of(e.getKey());
            if (!ours(level.getBlockState(p), e.getValue())) continue;
            if (now != null) continue; // laid again below with the new kind
            boolean ground = e.getValue() == CENTER || e.getValue() == EDGE;
            restore.add(new ModuleBuilder.Op(p, ground ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState()));
        }
        restore.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        List<ModuleBuilder.Op> lay = new ArrayList<>();
        List<ModuleBuilder.Op> clear = new ArrayList<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (Map.Entry<Long, Byte> e : want.entrySet()) {
            BlockPos p = BlockPos.of(e.getKey());
            BlockState target = block(theme, e.getValue());
            if (e.getValue() == CENTER || e.getValue() == EDGE) {
                // plants, snow and fallen logs over the road go
                for (int dy = 1; dy <= 3; dy++) {
                    BlockPos q = p.above(dy);
                    BlockState s = level.getBlockState(q);
                    if (!s.isAir() && ModuleBuilder.natural(s) && !want.containsKey(q.asLong())) clear.add(new ModuleBuilder.Op(q, air));
                }
            }
            if (!ModuleBuilder.same(level.getBlockState(p), target)) lay.add(new ModuleBuilder.Op(p, target));
        }
        clear.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        lay.sort((a, b) -> Integer.compare(a.pos().getY(), b.pos().getY()));
        List<ModuleBuilder.Op> ops = new ArrayList<>(restore);
        ops.addAll(clear);
        ops.addAll(lay);
        return ops;
    }

    /**
     * Before a building goes up on a spot: road and lamp blocks under its footprint are taken back (to grass or air)
     * and forgotten, so nothing of the old road is left inside it. The network is laid again once it stands.
     */
    static List<ModuleBuilder.Op> clearFor(ServerLevel level, Clan clan, Area f) {
        List<ModuleBuilder.Op> ops = new ArrayList<>();
        for (var it = clan.roads.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Byte> e = it.next();
            BlockPos p = BlockPos.of(e.getKey());
            if (!f.contains(clan.heartDim, p.getX(), p.getZ())) continue;
            it.remove();
            if (!ours(level.getBlockState(p), e.getValue())) continue;
            boolean ground = e.getValue() == CENTER || e.getValue() == EDGE;
            ops.add(new ModuleBuilder.Op(p, ground ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState()));
        }
        ops.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        markDirty(clan);
        return ops;
    }

    /** True if pos holds a block a clan's roads laid (repairs leave those alone). */
    static boolean laid(ServerLevel level, BlockPos pos) {
        long key = pos.asLong();
        for (Clan c : KingdomData.get(level.getServer()).clans().values()) if (c.roads.containsKey(key)) return true;
        return false;
    }

    /** The ground and buildings around a kingdom, one column per block, for routing. */
    static final class Grid {
        final ServerLevel level;
        final Clan clan;
        final int ox, oz, w, d;
        final int[] h;
        final boolean[] open;
        /** Inside a building's plot (its own ground layer): walkable, but roads prefer not to cut across yards. */
        final boolean[] yard;
        /** Next to a building's walls: roads keep a step away so their edges fit. */
        final boolean[] hug;
        /** Ground the road may be laid on (natural, or already road); other walkable ground (courtyard floors) is kept. */
        final boolean[] paint;
        /** Already part of the network: new roads join it cheaply. */
        final boolean[] net;

        Grid(ServerLevel level, Clan clan) {
            this.level = level;
            this.clan = clan;
            Area a = clan.territory().grow(REACH);
            ox = a.minX();
            oz = a.minZ();
            w = a.maxX() - a.minX() + 1;
            d = a.maxZ() - a.minZ() + 1;
            h = new int[w * d];
            open = new boolean[w * d];
            yard = new boolean[w * d];
            hug = new boolean[w * d];
            paint = new boolean[w * d];
            net = new boolean[w * d];
            boolean[] solid = new boolean[w * d];
            // a building's own ground layer: under an arch, porch or gatehouse roof the heightmap finds the roof, not the floor
            int[] floor = new int[w * d];
            java.util.Arrays.fill(floor, Integer.MIN_VALUE);
            List<Clan.PlacedModule> all = new ArrayList<>(clan.modules);
            all.addAll(clan.walls);
            for (Clan.PlacedModule m : all) {
                for (Map.Entry<BlockPos, BlockState> e : ModuleBlocks.blocks(m).entrySet()) {
                    BlockPos p = e.getKey();
                    int i = index(p.getX(), p.getZ());
                    if (i < 0) continue;
                    int dy = p.getY() - m.origin.getY();
                    if (dy == 0) {
                        yard[i] = true;
                        floor[i] = Math.max(floor[i], p.getY());
                    }
                    else if (dy >= 1 && dy <= 2 && inTheWay(level, p, e.getValue())) solid[i] = true;
                }
            }
            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    int i = x * d + z;
                    int wx = ox + x, wz = oz + z;
                    int y = floor[i] != Integer.MIN_VALUE ? floor[i] : ModuleBuilder.groundY(level, wx, wz);
                    // our own lamp posts aren't ground: look under them
                    for (int k = 0; k < 4; k++) {
                        Byte laid = clan.roads.get(BlockPos.asLong(wx, y, wz));
                        if (laid == null || (laid != POST && laid != LAMP)) break;
                        y--;
                    }
                    h[i] = y;
                    if (solid[i]) continue;
                    q.set(wx, y, wz);
                    BlockState ground = level.getBlockState(q);
                    if (!ground.getFluidState().isEmpty()) continue;
                    boolean road = clan.roads.containsKey(q.asLong());
                    boolean nat = ModuleBuilder.natural(ground);
                    if (!(nat || road || yard[i])) continue;
                    boolean clear = true;
                    for (int dy = 1; dy <= 2 && clear; dy++) {
                        q.set(wx, y + dy, wz);
                        BlockState s = level.getBlockState(q);
                        if (inTheWay(level, q, s) && !ModuleBuilder.natural(s) && !clan.roads.containsKey(q.asLong())) clear = false;
                    }
                    if (!clear) continue;
                    open[i] = true;
                    paint[i] = nat || road;
                }
            }
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    int i = x * d + z;
                    for (int[] s : SIDES) {
                        int j = at(x + s[0], z + s[1]);
                        if (j >= 0 && solid[j]) hug[i] = true;
                    }
                }
            }
        }

        static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

        /**
         * True for a block a walker can't pass: anything with a body. Carpets, doormats and snow layers are walked over
         * (the Keep's doorway has a carpet: counting it as a wall left the Keep with no way out, so no roads at all).
         */
        static boolean inTheWay(ServerLevel level, BlockPos p, BlockState s) {
            var shape = s.getCollisionShape(level, p);
            return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.2;
        }

        int index(int wx, int wz) {
            return at(wx - ox, wz - oz);
        }

        int at(int x, int z) {
            return x < 0 || z < 0 || x >= w || z >= d ? -1 : x * d + z;
        }

        /** The first open column straight out of a building's front door (x z), or null. */
        @Nullable
        int[] doorFront(Clan.PlacedModule m) {
            ModuleDefinition def = Definitions.modules().get(m.module);
            if (def == null || def.snap() == ModuleDefinition.Snap.FREE) return null;
            int[] door = def.level(m.level).marks().get("door");
            if (door == null) return null;
            for (int step = 1; step <= 4; step++) {
                BlockPos p = ModuleBlocks.toWorld(def, m.origin, m.rot, door[0], door[1], door[2] + step);
                int i = index(p.getX(), p.getZ());
                if (i >= 0 && open[i]) return new int[] {p.getX(), p.getZ()};
            }
            return null;
        }

        /**
         * The cheapest walk from start to goal (a column index), or to any column already in the network when goal is
         * -1. Steps up or down one block at most. Turns, slopes, yards and building walls cost extra, joining the
         * network is cheap, so roads come out straight and share their trunks.
         */
        @Nullable
        List<Integer> route(int start, int goal) {
            if (start < 0 || !open[start]) return null;
            if (goal == -1 && net[start]) return null;
            if (goal >= 0 && !open[goal]) return null;
            int n = w * d * 4;
            float[] cost = new float[n];
            java.util.Arrays.fill(cost, Float.MAX_VALUE);
            int[] from = new int[n];
            PriorityQueue<long[]> queue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
            for (int dir = 0; dir < 4; dir++) {
                cost[start * 4 + dir] = 0;
                from[start * 4 + dir] = -1;
                queue.add(new long[] {0, start * 4L + dir});
            }
            int gx = goal >= 0 ? goal / d : 0, gz = goal >= 0 ? goal % d : 0;
            int found = -1;
            int visited = 0;
            while (!queue.isEmpty() && visited < 400_000) {
                long[] top = queue.poll();
                int s = (int) top[1];
                int i = s / 4, dir = s % 4;
                float c = cost[s];
                if (top[0] > (long) ((c + heuristic(i, goal, gx, gz)) * 1000) + 1) continue;
                visited++;
                if (goal >= 0 ? i == goal : net[i] && i != start) {
                    found = s;
                    break;
                }
                int x = i / d, z = i % d;
                for (int nd = 0; nd < 4; nd++) {
                    int j = at(x + SIDES[nd][0], z + SIDES[nd][1]);
                    if (j < 0 || !open[j] || Math.abs(h[j] - h[i]) > 1) continue;
                    float step = net[j] ? 0.3f : 1f;
                    if (nd != dir) step += 0.6f;
                    if (h[j] != h[i]) step += 1.5f;
                    if (yard[j] && !net[j]) step += 0.5f;
                    if (hug[j]) step += 0.8f;
                    int t = j * 4 + nd;
                    float nc = c + step;
                    if (nc < cost[t]) {
                        cost[t] = nc;
                        from[t] = s;
                        queue.add(new long[] {(long) ((nc + heuristic(j, goal, gx, gz)) * 1000), t});
                    }
                }
            }
            if (found < 0) return null;
            List<Integer> path = new ArrayList<>();
            for (int s = found; s >= 0; s = from[s]) path.add(0, s / 4);
            return path;
        }

        /** How many columns can be walked to from a column (for the boot check's log). */
        int reach(int start) {
            if (start < 0 || !open[start]) return 0;
            boolean[] seen = new boolean[w * d];
            java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
            todo.add(start);
            seen[start] = true;
            int count = 0;
            while (!todo.isEmpty()) {
                int i = todo.poll();
                count++;
                for (int[] s : SIDES) {
                    int j = at(i / d + s[0], i % d + s[1]);
                    if (j < 0 || seen[j] || !open[j] || Math.abs(h[j] - h[i]) > 1) continue;
                    seen[j] = true;
                    todo.add(j);
                }
            }
            return count;
        }

        float heuristic(int i, int goal, int gx, int gz) {
            if (goal < 0) return 0;
            return 0.3f * (Math.abs(i / d - gx) + Math.abs(i % d - gz));
        }

        List<Integer> mark(List<Integer> path) {
            for (int i : path) net[i] = true;
            return path;
        }

        /** Road blocks for the routed paths: the path down the middle, edges either side, lamp posts along the way. */
        void lay(List<List<Integer>> paths, Map<Long, Byte> out) {
            Set<Integer> center = new HashSet<>();
            for (List<Integer> p : paths) for (int i : p) if (paint[i]) center.add(i);
            for (int i : center) out.put(BlockPos.asLong(ox + i / d, h[i], oz + i % d), CENTER);
            Set<Integer> edge = new HashSet<>();
            for (int i : center) {
                int x = i / d, z = i % d;
                for (int[] s : SIDES) {
                    int j = at(x + s[0], z + s[1]);
                    if (j < 0 || center.contains(j) || !open[j] || !paint[j] || Math.abs(h[j] - h[i]) > 1) continue;
                    edge.add(j);
                }
            }
            for (int j : edge) out.put(BlockPos.asLong(ox + j / d, h[j], oz + j % d), EDGE);
            // lamp posts two blocks off the middle, every few blocks, on open natural ground
            Set<Integer> lamps = new HashSet<>();
            for (List<Integer> p : paths) {
                for (int k = LAMP_EVERY / 2; k + 1 < p.size(); k += LAMP_EVERY) {
                    int i = p.get(k), next = p.get(k + 1);
                    int dx = next / d - i / d, dz = next % d - i % d;
                    for (int side : new int[] {1, -1}) {
                        int j = at(i / d - dz * 2 * side, i % d + dx * 2 * side);
                        if (j < 0 || !open[j] || !paint[j] || yard[j] || center.contains(j) || edge.contains(j) || nearLamp(lamps, j)) continue;
                        if (!roomForLamp(j)) continue;
                        lamps.add(j);
                        int wx = ox + j / d, wz = oz + j % d;
                        out.put(BlockPos.asLong(wx, h[j] + 1, wz), POST);
                        out.put(BlockPos.asLong(wx, h[j] + 2, wz), POST);
                        out.put(BlockPos.asLong(wx, h[j] + 3, wz), LAMP);
                        break;
                    }
                }
            }
        }

        boolean nearLamp(Set<Integer> lamps, int j) {
            for (int l : lamps) if (Math.abs(l / d - j / d) + Math.abs(l % d - j % d) < LAMP_EVERY - 2) return true;
            return false;
        }

        boolean roomForLamp(int j) {
            for (int dy = 1; dy <= 3; dy++) {
                BlockPos p = new BlockPos(ox + j / d, h[j] + dy, oz + j % d);
                // a lamp post of ours already standing here is room enough: it stays where it is
                if (clan.roads.containsKey(p.asLong())) continue;
                BlockState s = level.getBlockState(p);
                if (!s.isAir() && !(s.canBeReplaced() && ModuleBuilder.natural(s))) return false;
            }
            return true;
        }
    }

    // ------------------------------------------------------------ ground round a plot

    /**
     * Slopes the land round a new building's plot over {@link #BLEND} blocks, so the plot meets the ground around it
     * instead of standing on a ledge or in a pit. Natural ground only, never another plot, the walls or a road.
     */
    static List<ModuleBuilder.Op> blendOps(ServerLevel level, Clan clan, Clan.PlacedModule m, ModuleDefinition def) {
        return blendOps(level, clan, m, def, clan.territory().grow(2));
    }

    /**
     * The same for a gatehouse of the wall ring, inside and outside the gate: the way through isn't left in a pit or
     * on a step where the ground beside the wall is higher or lower (play test 2026-12-18: "a dirt pit beside the wall").
     */
    static List<ModuleBuilder.Op> blendGateOps(ServerLevel level, Clan clan, Clan.PlacedModule gate, ModuleDefinition def) {
        return blendOps(level, clan, gate, def, clan.walledLand().grow(BLEND + 2));
    }

    private static List<ModuleBuilder.Op> blendOps(ServerLevel level, Clan clan, Clan.PlacedModule m, ModuleDefinition def, Area land) {
        Area f = Planner.footprint(m, def, clan.heartDim);
        List<Area> taken = new ArrayList<>();
        for (Clan.PlacedModule o : clan.modules) {
            ModuleDefinition od = Definitions.modules().get(o.module);
            if (o != m && od != null && od.snap() != ModuleDefinition.Snap.FREE) taken.add(Planner.footprint(o, od, clan.heartDim));
        }
        for (Clan.PlacedModule o : clan.walls) {
            ModuleDefinition od = Definitions.modules().get(o.module);
            if (o != m && od != null) taken.add(Planner.footprint(o, od, clan.heartDim));
        }
        int y0 = m.origin.getY();
        List<ModuleBuilder.Op> cut = new ArrayList<>();
        List<ModuleBuilder.Op> fill = new ArrayList<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        for (int x = f.minX() - BLEND; x <= f.maxX() + BLEND; x++) {
            columns:
            for (int z = f.minZ() - BLEND; z <= f.maxZ() + BLEND; z++) {
                if (f.contains(clan.heartDim, x, z) || !land.contains(clan.heartDim, x, z)) continue;
                for (Area t : taken) if (t.contains(clan.heartDim, x, z)) continue columns;
                int dist = Math.max(Math.max(f.minX() - x, x - f.maxX()), Math.max(f.minZ() - z, z - f.maxZ()));
                int g = ModuleBuilder.groundY(level, x, z);
                if (Math.abs(g - y0) <= 1 || Math.abs(g - y0) > 10) continue;
                BlockPos top = new BlockPos(x, g, z);
                BlockState ground = level.getBlockState(top);
                if (!ModuleBuilder.natural(ground) || !ground.getFluidState().isEmpty() || clan.roads.containsKey(top.asLong())) continue;
                int target = (int) Math.round(y0 + (g - y0) * dist / (double) (BLEND + 1));
                if (target == g) continue;
                if (g > target) {
                    List<ModuleBuilder.Op> col = new ArrayList<>();
                    for (int y = g + 3; y > target; y--) {
                        BlockPos p = new BlockPos(x, y, z);
                        BlockState s = level.getBlockState(p);
                        if (s.isAir()) continue;
                        // trees stay (no floating canopies), so does anything players put there
                        if (!ModuleBuilder.natural(s) || s.is(net.minecraft.tags.BlockTags.LOGS)) continue columns;
                        col.add(new ModuleBuilder.Op(p, air));
                    }
                    cut.addAll(col);
                    fill.add(new ModuleBuilder.Op(new BlockPos(x, target, z), grass));
                } else {
                    // anything growing on the old ground would end up buried: fine, it's under the new ground
                    for (int y = g; y < target; y++) fill.add(new ModuleBuilder.Op(new BlockPos(x, y, z), dirt));
                    BlockPos p = new BlockPos(x, target, z);
                    BlockState s = level.getBlockState(p);
                    if (!s.isAir() && !(s.canBeReplaced() && ModuleBuilder.natural(s))) continue;
                    fill.add(new ModuleBuilder.Op(p, grass));
                }
            }
        }
        cut.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
        fill.sort((a, b) -> Integer.compare(a.pos().getY(), b.pos().getY()));
        cut.addAll(fill);
        return cut;
    }
}
