package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.Arrays;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleShape;
import com.dominiontrademarketing.kingdomcore.rules.WallLayout;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The plot map of the Kingdom Book's Build tab: the land seen from above as its 16 x 16 plots, and building on a plot
 * by clicking it (play test 2026-12-18: placing with a held blueprint was "clunky"). References: Anno, Manor Lords,
 * Stardew's Robin and the Clash of Clans village map, where you pick the spot on a map and press build.
 *
 * <p>Each plot gets one letter: {@code B} a building stands on it, {@code g} the plot inside a gate (kept open for the
 * road), {@code h} the Heart's plot before the Keep is up, {@code f} too far from the town, {@code s} too steep, and
 * {@code .} open. The server checks everything again when the player presses Build.
 */
public final class KingdomPlots {
    private KingdomPlots() {}

    /** The plot map for the book, or null before the Heart is planted. */
    static JsonObject json(ServerLevel level, Clan clan) {
        Area land = clan.territory();
        if (land == null) return null;
        int cell = KingdomTiers.CELL;
        int n = land.width() / cell;
        String dim = land.dim();
        boolean first = Planner.firstKeep(clan);
        List<Area> gates = WallLayout.gatePlots(land);
        int max = Definitions.kingdom().maxFoundation();
        JsonArray rows = new JsonArray();
        for (int j = 0; j < n; j++) {
            StringBuilder row = new StringBuilder();
            for (int i = 0; i < n; i++) {
                Area here = new Area(dim, land.minX() + i * cell, land.minZ() + j * cell, land.minX() + i * cell + cell - 1, land.minZ() + j * cell + cell - 1);
                row.append(status(level, clan, land, here, gates, first, max));
            }
            rows.add(row.toString());
        }
        JsonObject o = new JsonObject();
        o.addProperty("n", n);
        o.addProperty("minX", land.minX());
        o.addProperty("minZ", land.minZ());
        o.add("rows", rows);
        o.addProperty("first", first);
        o.addProperty("walls", clan.wallTier == clan.tier && !clan.walls.isEmpty());
        if (clan.hasHeart()) {
            o.addProperty("heartI", Math.floorDiv(clan.heart.getX() - land.minX(), cell));
            o.addProperty("heartJ", Math.floorDiv(clan.heart.getZ() - land.minZ(), cell));
        }
        return o;
    }

    private static char status(ServerLevel level, Clan clan, Area land, Area here, List<Area> gates, boolean first, int max) {
        for (Clan.PlacedModule m : clan.modules) {
            ModuleDefinition def = Definitions.modules().get(m.module);
            if (def == null || def.snap() == ModuleDefinition.Snap.FREE) continue;
            if (Planner.footprint(m, def, here.dim()).intersects(here)) return 'B';
        }
        if (first) {
            if (here.contains(clan.heartDim, clan.heart.getX(), clan.heart.getZ())) return 'h';
        } else {
            for (Area g : gates) if (g.intersects(here)) return 'g';
            if (Planner.townProblem(clan, land, here, null, here.dim()) != null) return 'f';
        }
        return steep(level, here, max) ? 's' : '.';
    }

    /** The same ground test the Planner makes, for a plot whose chunk is loaded (a plot is exactly one chunk). */
    private static boolean steep(ServerLevel level, Area here, int max) {
        if (!level.hasChunk(here.minX() >> 4, here.minZ() >> 4)) return false;
        int x0 = here.minX();
        int z0 = here.minZ();
        int[] ys = {
                ModuleBuilder.groundY(level, x0, z0),
                ModuleBuilder.groundY(level, x0 + 15, z0),
                ModuleBuilder.groundY(level, x0, z0 + 15),
                ModuleBuilder.groundY(level, x0 + 15, z0 + 15),
                ModuleBuilder.groundY(level, x0 + 8, z0 + 8)};
        Arrays.sort(ys);
        int y0 = ys[2];
        for (int x = x0; x <= here.maxX(); x += 3) {
            for (int z = z0; z <= here.maxZ(); z += 3) {
                int g = ModuleBuilder.groundY(level, x, z);
                if (g < y0 - max || g > y0 + 12) return true;
            }
        }
        return false;
    }

    /** Where a placed building sits on the plot map: {i, j, plots across, plots down}, or null for decor. */
    static int[] cellOf(Clan clan, Clan.PlacedModule m, ModuleDefinition def) {
        Area land = clan.territory();
        if (land == null || def.snap() == ModuleDefinition.Snap.FREE) return null;
        int cell = KingdomTiers.CELL;
        Area f = Planner.footprint(m, def, land.dim());
        int i0 = Math.floorDiv(f.minX() - land.minX(), cell);
        int j0 = Math.floorDiv(f.minZ() - land.minZ(), cell);
        int i1 = Math.floorDiv(f.maxX() - land.minX(), cell);
        int j1 = Math.floorDiv(f.maxZ() - land.minZ(), cell);
        return new int[] {i0, j0, i1 - i0 + 1, j1 - j0 + 1};
    }

    /** Moves a placed building onto plot i j (the King only; free, like the move blueprint). */
    public static Component move(ServerPlayer player, int i, int j, int rot, int uid) {
        Clan clan = Kingdoms.clanOf(player);
        Clan.PlacedModule m = clan == null ? null : clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        return build(player, i, j, rot, m.module, m.theme, m.uid);
    }

    /**
     * Builds (or, with {@code moveUid}, moves) a building onto plot i j of the land, its door facing {@code rot}
     * (0 south, 1 west, 2 north, 3 east). Opens the book again on the same plot, with what happened.
     */
    public static Component build(ServerPlayer player, int i, int j, int rot, String moduleId, String themeId, int moveUid) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Area land = clan.territory();
        if (land == null) return Chat.error("Plant your Kingdom Heart first.");
        int n = land.width() / KingdomTiers.CELL;
        Component msg;
        boolean ok = false;
        if (i < 0 || j < 0 || i >= n || j >= n) {
            msg = Chat.error("That plot is outside your land.");
        } else {
            ModuleDefinition def = Definitions.modules().get(moduleId);
            if (def == null) {
                msg = Chat.error("That building is out of date. Open the book again.");
            } else if (def.snap() != ModuleDefinition.Snap.CELL) {
                msg = Chat.error("Walls, towers and decorations are placed with their blueprint.");
            } else {
                int w = ModuleShape.width(def.sizeX(), def.sizeZ(), rot) / KingdomTiers.CELL;
                int d = ModuleShape.depth(def.sizeX(), def.sizeZ(), rot) / KingdomTiers.CELL;
                if (i + Math.max(1, w) > n || j + Math.max(1, d) > n) {
                    msg = Chat.error("The " + def.name() + " is " + Math.max(1, w) + " x " + Math.max(1, d) + " plots: it doesn't fit there.");
                } else {
                    BlockPos target = new BlockPos(land.minX() + i * KingdomTiers.CELL + 8, player.getBlockY(), land.minZ() + j * KingdomTiers.CELL + 8);
                    Kingdoms.Placed placed = Kingdoms.placeResult(player, moduleId, themeId, target, rot & 3, moveUid);
                    msg = placed.message();
                    ok = placed.ok();
                }
            }
        }
        if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer)) {
            KingdomBook.open(player, "build", new KingdomBook.Notice(msg.getString(), ok, i, j, moduleId, rot & 3));
        }
        return msg;
    }
}
