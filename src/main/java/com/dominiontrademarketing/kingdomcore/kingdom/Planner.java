package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.Arrays;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleShape;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Works out where a module would go for a target block (snapping and rotation), and whether it can go there.
 */
public final class Planner {
    private Planner() {}

    /**
     * A planned spot. {@code origin} is the rotated footprint's min corner at the module's ground layer.
     * {@code problem} is null when the module can be built here.
     */
    public record Plan(ModuleDefinition def, BlockPos origin, int rot, int width, int depth, int height,
                       @Nullable String problem, BlockPos door) {
        public boolean ok() {
            return problem == null;
        }

        public Area area(String dim) {
            return new Area(dim, origin.getX(), origin.getZ(), origin.getX() + width - 1, origin.getZ() + depth - 1);
        }
    }

    static boolean isEdge(ModuleDefinition def) {
        return def.snap() == ModuleDefinition.Snap.EDGE || def.snap() == ModuleDefinition.Snap.CORNER;
    }

    private static boolean inAny(java.util.List<Area> areas, String dim, int x, int z) {
        for (Area a : areas) if (a.contains(dim, x, z)) return true;
        return false;
    }

    public static Area footprint(Clan.PlacedModule m, ModuleDefinition def, String dim) {
        int w = ModuleShape.width(def.sizeX(), def.sizeZ(), m.rot);
        int d = ModuleShape.depth(def.sizeX(), def.sizeZ(), m.rot);
        return new Area(dim, m.origin.getX(), m.origin.getZ(), m.origin.getX() + w - 1, m.origin.getZ() + d - 1);
    }

    /** The tallest shape of a module at a level, across roof styles. */
    public static int height(ModuleDefinition def, int level) {
        int h = 0;
        for (ModuleDefinition.Shape s : def.level(level).shapes().values()) h = Math.max(h, s.height());
        return h;
    }

    /**
     * @param target the block the player is looking at
     * @param moving a module being moved (ignored for overlap checks), or null
     */
    public static Plan plan(ServerLevel level, Clan clan, ModuleDefinition def, int buildLevel, BlockPos target, int rot,
                            @Nullable Clan.PlacedModule moving) {
        // The Keep can only stand on the Heart's cell, so it snaps there wherever in the kingdom the player looks:
        // aiming at a cell edge (or sliding off the Heart) no longer puts it one cell over.
        if (def.isCore() && clan.hasHeart() && clan.heartDim.equals(level.dimension().location().toString())) target = clan.heart;
        int[] s = ModuleShape.snap(def.snap(), def.sizeX(), def.sizeZ(), target.getX(), target.getZ(), rot, KingdomTiers.CELL);
        int r = s[2];
        int w = ModuleShape.width(def.sizeX(), def.sizeZ(), r);
        int d = ModuleShape.depth(def.sizeX(), def.sizeZ(), r);
        int height = height(def, buildLevel);
        int y0;
        if (def.snap() == ModuleDefinition.Snap.FREE) {
            y0 = target.getY();
        } else {
            int[] ys = {
                    ModuleBuilder.groundY(level, s[0], s[1]),
                    ModuleBuilder.groundY(level, s[0] + w - 1, s[1]),
                    ModuleBuilder.groundY(level, s[0], s[1] + d - 1),
                    ModuleBuilder.groundY(level, s[0] + w - 1, s[1] + d - 1),
                    ModuleBuilder.groundY(level, s[0] + w / 2, s[1] + d / 2)};
            Arrays.sort(ys);
            y0 = ys[2];
        }
        BlockPos origin = new BlockPos(s[0], y0, s[1]);
        int[] doorLocal = def.level(buildLevel).marks().getOrDefault("door", new int[] {def.sizeX() / 2, 1, def.sizeZ() - 1});
        BlockPos door = ModuleBlocks.toWorld(def, origin, r, doorLocal[0], doorLocal[1], doorLocal[2]);
        Plan plan = new Plan(def, origin, r, w, d, height, null, door);
        String problem = problem(level, clan, def, plan, moving);
        return problem == null ? plan : new Plan(def, origin, r, w, d, height, problem, door);
    }

    @Nullable
    private static String problem(ServerLevel level, Clan clan, ModuleDefinition def, Plan plan, @Nullable Clan.PlacedModule moving) {
        if (!clan.hasHeart()) return "Plant your Kingdom Heart first.";
        String dim = level.dimension().location().toString();
        Area land = clan.territory();
        Area here = plan.area(dim);
        if (land == null || !land.contains(dim, here.minX(), here.minZ()) || !land.contains(dim, here.maxX(), here.maxZ())) {
            return "Outside your kingdom's land.";
        }
        boolean coversHeart = here.contains(clan.heartDim, clan.heart.getX(), clan.heart.getZ());
        if (def.isCore() && !coversHeart) return "The " + def.name() + " goes on the Kingdom Heart's cell.";
        if (!def.isCore() && coversHeart) return "That's where the Kingdom Heart stands.";
        // Buildings own whole cells. Walls, towers and roads may share cells with each other (the newer one wins
        // where they meet) but not with a building. Decor goes anywhere its blocks fit.
        boolean mineCell = def.snap() == ModuleDefinition.Snap.CELL;
        boolean mineEdge = isEdge(def);
        java.util.List<Area> overwrite = new java.util.ArrayList<>();
        for (Clan.PlacedModule m : clan.modules) {
            if (m == moving) continue;
            ModuleDefinition other = Definitions.modules().get(m.module);
            if (other == null) continue;
            Area there = footprint(m, other, dim);
            if (!there.intersects(here)) continue;
            boolean otherCell = other.snap() == ModuleDefinition.Snap.CELL;
            if ((mineCell && (otherCell || isEdge(other))) || (mineEdge && otherCell)) {
                return "Overlaps your " + other.nameIn(m.theme) + ".";
            }
            if (mineEdge && isEdge(other)) overwrite.add(there);
        }
        if (def.snap() != ModuleDefinition.Snap.FREE) {
            int max = Definitions.kingdom().maxFoundation();
            for (int x = here.minX(); x <= here.maxX(); x += 3) {
                for (int z = here.minZ(); z <= here.maxZ(); z += 3) {
                    int g = ModuleBuilder.groundY(level, x, z);
                    if (g < plan.origin().getY() - max) return "Too steep: the ground drops more than " + max + " blocks.";
                    if (g > plan.origin().getY() + 12) return "Too steep: a hill rises more than 12 blocks.";
                }
            }
        }
        Area old = null;
        if (moving != null) {
            ModuleDefinition md = Definitions.modules().get(moving.module);
            if (md != null) old = footprint(moving, md, dim);
        }
        int blocked = 0;
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int top = plan.origin().getY() + plan.height();
        for (int x = here.minX(); x <= here.maxX(); x++) {
            for (int z = here.minZ(); z <= here.maxZ(); z++) {
                for (int y = plan.origin().getY(); y <= top; y++) {
                    p.set(x, y, z);
                    if (p.equals(clan.heart)) continue;
                    if (old != null && old.contains(dim, x, z)) continue;
                    if (inAny(overwrite, dim, x, z)) continue;
                    BlockState s = level.getBlockState(p);
                    if (!ModuleBuilder.natural(s)) {
                        blocked++;
                        kinds.merge(s.getBlock().getName().getString(), 1, Integer::sum);
                    }
                }
            }
        }
        if (blocked > 0) {
            // say which, so players know what to clear (and we spot natural blocks the list misses)
            StringBuilder which = new StringBuilder();
            kinds.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3)
                    .forEach(e -> which.append(which.length() == 0 ? "" : ", ").append(e.getValue()).append(" ").append(e.getKey()));
            return blocked + " of your own blocks are in the way (" + which + ").";
        }
        return null;
    }
}
