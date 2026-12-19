package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.rules.WallLayout;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Every kingdom gets its own wall ring for free (play test 2026-12-18: "Kingdoms need walls definitely by default"):
 * walls round the land, a gatehouse in the middle of each side and a tower on each corner, in the Keep's theme. It is
 * built once the Keep stands and rebuilt further out, one level stronger every second tier, when the kingdom grows.
 * Like Stronghold or Clash of Clans, the walls come with the castle; raiders march in through the gates.
 *
 * <p>The ring stands in the band just outside the land ({@link KingdomTiers#WALL_BAND}), which the clan owns too, so
 * it never takes a plot. A piece is skipped where a player's own blocks are in the way or another kingdom's band is.
 */
public final class KingdomWalls {
    private KingdomWalls() {}

    /** The theme the walls take: the Keep's. */
    @Nullable
    static String theme(Clan clan) {
        Clan.PlacedModule keep = clan.firstOf("keep");
        if (keep != null) return keep.theme;
        return clan.themes.isEmpty() ? null : clan.themes.iterator().next();
    }

    /**
     * Every few seconds: builds or moves the ring of one clan whose ring is missing, out of date (tier or theme changed)
     * or was never built, once the builders are free and the ground there is loaded. Returns true if it queued work.
     */
    public static boolean tick(MinecraftServer server) {
        if (ModuleBuilder.busy()) return false;
        ServerLevel level = server.overworld();
        for (Clan clan : KingdomData.get(server).clans().values()) {
            if (!wanted(clan)) continue;
            if (build(level, clan)) return true;
        }
        return false;
    }

    /** True when the clan's ring should be (re)built now. */
    static boolean wanted(Clan clan) {
        if (clan.heart == null || !Area.OVERWORLD.equals(clan.heartDim)) return false;
        Clan.PlacedModule keep = clan.firstOf("keep");
        if (keep == null || keep.blueprint == 0) return false; // wait until the Keep is finished
        String theme = theme(clan);
        return theme != null && (clan.wallTier != clan.tier || !theme.equals(clan.wallTheme) || clan.wallBuild != BUILD);
    }

    /**
     * Queues the old ring's removal and the new ring's build. Returns false (and changes nothing) when part of the ring
     * isn't loaded yet.
     */
    static boolean build(ServerLevel level, Clan clan) {
        String themeId = theme(clan);
        ThemeDefinition theme = themeId == null ? null : Definitions.themes().get(themeId);
        Area land = clan.territory();
        if (theme == null || land == null) return false;
        Area band = land.grow(KingdomTiers.WALL_BAND);
        if (!level.hasChunksAt(band.minX(), band.minZ(), band.maxX(), band.maxZ())) return false;
        for (Clan.PlacedModule old : clan.walls) {
            Area f = footprint(old);
            if (f != null && !level.hasChunksAt(f.minX(), f.minZ(), f.maxX(), f.maxZ())) return false;
        }
        int level0 = WallLayout.level(clan.tier);
        List<ModuleBuilder.Op> ops = new ArrayList<>();
        boolean sameSpot = clan.wallTier == clan.tier && !clan.walls.isEmpty() && clan.wallBuild == BUILD;
        if (sameSpot) {
            // only the theme changed: swap each piece's blocks in place, player-changed blocks stay
            for (Clan.PlacedModule m : clan.walls) {
                Map<BlockPos, BlockState> before = ModuleBlocks.blocks(m);
                m.theme = themeId;
                ops.addAll(ModuleBuilder.changeOps(level, before, ModuleBlocks.blocks(m), new int[1]));
            }
        } else {
            // the old ring goes first. Everything about the new one is worked out as if it were already gone: live
            // 2026-12-19 the rebuild read the old wall's top as the ground, so the new ring stood on it and was left
            // hanging in the air once the old one came down
            java.util.Set<Long> away = new java.util.HashSet<>();
            // the old ring's ground layer stays (as grass) but is no player's block in the new ring's way
            java.util.Set<Long> oldRing = new java.util.HashSet<>();
            List<ModuleBuilder.Op> removals = new ArrayList<>();
            for (Clan.PlacedModule old : clan.walls) {
                Map<BlockPos, BlockState> blocks = ModuleBlocks.blocks(old);
                // its ground layer turns to grass and stays as ground; everything above it goes
                for (Map.Entry<BlockPos, BlockState> e : blocks.entrySet()) {
                    if (e.getValue().isAir()) continue;
                    oldRing.add(e.getKey().asLong());
                    if (e.getKey().getY() > old.origin.getY()) away.add(e.getKey().asLong());
                }
                removals.addAll(ModuleBuilder.removeOps(level, blocks, old.origin.getY()));
                // only a ring from the broken rebuild (BUILD 2) can be left hanging; any other ring over air stands
                // on purpose (a foundation can reach only so deep, the boot check builds on a platform in the sky)
                if (clan.wallBuild == BROKEN_BUILD) removals.addAll(hangingFoundation(level, old, away));
            }
            removals.sort((a, b) -> Integer.compare(b.pos().getY(), a.pos().getY()));
            ops.addAll(removals);
            clan.walls.clear();
            int skipped = 0;
            // every piece and the ground under it
            List<WallLayout.Piece> pieces = new ArrayList<>();
            List<ModuleDefinition> defs = new ArrayList<>();
            List<Area> spots = new ArrayList<>();
            for (WallLayout.Piece p : WallLayout.layout(land)) {
                ModuleDefinition def = Definitions.modules().get(p.module());
                if (def == null) continue;
                Area f = WallLayout.footprint(clan.heartDim, p, def.sizeX(), def.sizeZ());
                if (otherKingdom(level, clan, f)) {
                    skipped++;
                    continue;
                }
                pieces.add(p);
                defs.add(def);
                spots.add(f);
            }
            int[] ys = heights(level, pieces, spots, level0 <= 1 ? 2 : 3, away);
            int deep = Math.max(Definitions.kingdom().maxFoundation(), FOUNDATION);
            for (int i = 0; i < pieces.size(); i++) {
                WallLayout.Piece p = pieces.get(i);
                ModuleDefinition def = defs.get(i);
                Area f = spots.get(i);
                int lv = Math.min(def.maxLevel(), level0);
                int y = ys[i];
                int height = Planner.height(def, lv);
                if (blocked(level, clan, f, y, height, q -> oldRing.contains(q) || away.contains(q))) {
                    skipped++;
                    continue;
                }
                Clan.PlacedModule m = new Clan.PlacedModule(clan.nextModuleId++, p.module(), themeId, lv, new BlockPos(p.x(), y, p.z()), p.rot(),
                        level.getGameTime());
                clan.walls.add(m);
                ModuleBuilder.evacuate(level, f.minX(), f.minZ(), f.maxX(), f.maxZ(), y - 2, y + height + 6, inside(level, clan, f));
                ops.addAll(ModuleBuilder.placeOps(level, ModuleBlocks.blocks(m), m.origin, f.maxX() - f.minX() + 1, f.maxZ() - f.minZ() + 1,
                        height, true, ModuleBlocks.state(theme, "FOUNDATION", 0), deep, q -> away.contains(q.asLong())));
            }
            if (skipped > 0) KingdomCore.LOGGER.info("Clan {}: {} wall pieces skipped (player blocks or a neighbour in the way)", clan.name, skipped);
        }
        boolean first = clan.wallTier < 0;
        clan.wallTier = clan.tier;
        clan.wallTheme = themeId;
        clan.wallBuild = BUILD;
        KingdomData.get(level.getServer()).setDirty();
        MinecraftServer server = level.getServer();
        KingdomCore.LOGGER.info("Clan {}: building the wall ring ({} pieces, level {}, {} blocks)", clan.name, clan.walls.size(), level0, ops.size());
        ModuleBuilder.queue(level, ops, () -> {
            for (Clan.PlacedModule m : clan.walls) m.blueprint = Kingdoms.stampOf(m);
            KingdomRoads.markDirty(clan);
            KingdomData.get(server).setDirty();
            Kingdoms.tell(server, clan, Component.literal(first ? "Builders raised your kingdom's walls, with a gate on every side."
                    : "Builders finished your kingdom's walls.").withStyle(ChatFormatting.GREEN));
        });
        return true;
    }

    @Nullable
    static Area footprint(Clan.PlacedModule m) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        return def == null ? null : Planner.footprint(m, def, Area.OVERWORLD);
    }

    /** The way the ring is built now. Raise it when the ring's shape or heights change: standing rings are rebuilt once. */
    static final int BUILD = 3;
    /** The rebuild that stood new rings on top of the old ones (2026-12-19): its rings may hang in the air. */
    static final int BROKEN_BUILD = 2;
    /** A piece is never raised more than this above its own ground to meet a neighbour (no wall on stilts). */
    static final int MAX_RAISE = 5;
    /** How far down a wall's foundation reaches where the ground falls away under it. */
    static final int FOUNDATION = 24;

    /**
     * The height each piece stands at, so the ring reads as one wall on rolling ground (play test 2026-12-18: wall
     * sections didn't meet each other): every piece starts on its own ground, then a piece more than {@code step}
     * blocks below a neighbour is raised to within a step of it (its foundation reaches down to the ground).
     */
    static int[] heights(ServerLevel level, List<WallLayout.Piece> pieces, List<Area> spots, int step, java.util.Set<Long> away) {
        int n = pieces.size();
        int[] raw = new int[n];
        for (int i = 0; i < n; i++) raw[i] = groundY(level, spots.get(i), away);
        return WallLayout.level(raw, spots, step, MAX_RAISE);
    }

    /** The middle ground height under a footprint, not counting blocks that are about to be taken away. */
    static int groundY(ServerLevel level, Area f, java.util.Set<Long> away) {
        int[] ys = {
                groundAt(level, f.minX(), f.minZ(), away), groundAt(level, f.maxX(), f.minZ(), away),
                groundAt(level, f.minX(), f.maxZ(), away), groundAt(level, f.maxX(), f.maxZ(), away),
                groundAt(level, (f.minX() + f.maxX()) / 2, (f.minZ() + f.maxZ()) / 2, away)};
        java.util.Arrays.sort(ys);
        return ys[2];
    }

    /** The top ground block at x z (like ModuleBuilder.groundY), looking through anything in {@code away}. */
    static int groundAt(ServerLevel level, int x, int z, java.util.Set<Long> away) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, ModuleBuilder.groundY(level, x, z), z);
        while (p.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(p);
            if (!away.contains(p.asLong()) && !s.isAir() && !s.canBeReplaced() && !s.is(net.minecraft.tags.BlockTags.LEAVES)) break;
            p.move(0, -1, 0);
        }
        return p.getY();
    }

    /**
     * The part of an old piece that would be left hanging (the ring left in the air by the 2026-12-19 bug): where the
     * column under its ground layer is air, or a run of the theme's foundation block with air below it, the ground
     * layer and that run go too, and are added to {@code away}. Foundation that stands on the ground stays.
     */
    static List<ModuleBuilder.Op> hangingFoundation(ServerLevel level, Clan.PlacedModule old, java.util.Set<Long> away) {
        List<ModuleBuilder.Op> ops = new ArrayList<>();
        Area f = footprint(old);
        ThemeDefinition t = Definitions.themes().get(old.theme);
        if (f == null || t == null) return ops;
        BlockState foundation = ModuleBlocks.state(t, "FOUNDATION", 0);
        BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int top = old.origin.getY();
        for (int x = f.minX(); x <= f.maxX(); x++) {
            for (int z = f.minZ(); z <= f.maxZ(); z++) {
                int bottom = top - 1;
                while (bottom > top - 1 - FOUNDATION && level.getBlockState(p.set(x, bottom, z)).equals(foundation)) bottom--;
                BlockState below = level.getBlockState(p.set(x, bottom, z));
                if (!below.isAir() && !below.canBeReplaced()) continue; // it stands on the ground
                for (int yy = top; yy > bottom; yy--) {
                    BlockPos q = new BlockPos(x, yy, z);
                    away.add(q.asLong());
                    ops.add(new ModuleBuilder.Op(q, air));
                }
            }
        }
        return ops;
    }

    static boolean blocked(ServerLevel level, Clan clan, Area f, int y, int height, java.util.function.LongPredicate ours) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = f.minX(); x <= f.maxX(); x++) {
            for (int z = f.minZ(); z <= f.maxZ(); z++) {
                for (int yy = y; yy <= y + height; yy++) {
                    p.set(x, yy, z);
                    BlockState s = level.getBlockState(p);
                    if (ModuleBuilder.natural(s) || clan.roads.containsKey(p.asLong()) || ours.test(p.asLong())) continue;
                    return true;
                }
            }
        }
        return false;
    }

    static boolean otherKingdom(ServerLevel level, Clan clan, Area f) {
        for (Clan c : KingdomData.get(level.getServer()).clans().values()) {
            if (c == clan) continue;
            Area w = c.walledLand();
            if (w != null && w.intersects(f)) return true;
        }
        return false;
    }

    /** A spot on the inner side of a piece, where anyone standing in its way is sent. */
    static BlockPos inside(ServerLevel level, Clan clan, Area f) {
        int cx = (f.minX() + f.maxX()) / 2;
        int cz = (f.minZ() + f.maxZ()) / 2;
        int hx = clan.heart.getX() - cx;
        int hz = clan.heart.getZ() - cz;
        double len = Math.max(1, Math.sqrt(hx * hx + hz * hz));
        int x = cx + (int) Math.round(hx / len * 9);
        int z = cz + (int) Math.round(hz / len * 9);
        return new BlockPos(x, ModuleBuilder.groundY(level, x, z) + 1, z);
    }

    /** The clan's gates as {x, z, outX, outZ} (see {@link WallLayout#gates}); empty when the ring isn't up. */
    public static List<int[]> gates(Clan clan) {
        Area land = clan.territory();
        if (land == null || clan.walls.isEmpty() || clan.wallTier != clan.tier) return List.of();
        List<int[]> out = new ArrayList<>();
        List<int[]> all = WallLayout.gates(land);
        // only gates whose gatehouse was actually built
        for (int[] g : all) {
            for (Clan.PlacedModule m : clan.walls) {
                if (!m.module.equals("gatehouse")) continue;
                Area f = footprint(m);
                if (f != null && f.contains(clan.heartDim, g[0], g[1])) {
                    out.add(g);
                    break;
                }
            }
        }
        return out;
    }

    /** The block changes that put the ring back to its blueprint (the Keep's Repair button fixes the walls too). */
    static List<ModuleBuilder.Op> repairOps(ServerLevel level, Clan clan) {
        List<ModuleBuilder.Op> ops = new ArrayList<>();
        for (Clan.PlacedModule m : clan.walls) {
            ModuleDefinition def = Definitions.modules().get(m.module);
            ThemeDefinition theme = Definitions.themes().get(m.theme);
            Area f = footprint(m);
            if (def == null || theme == null || f == null || !level.hasChunksAt(f.minX(), f.minZ(), f.maxX(), f.maxZ())) continue;
            ops.addAll(Kingdoms.repairOps(level, m, def, theme, Kingdoms.Fix.CHANGE));
        }
        return ops;
    }
}
