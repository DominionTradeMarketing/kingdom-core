package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class KingdomModulesTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core");

    private static JsonObject read(Path p) throws Exception {
        try (Reader r = Files.newBufferedReader(p)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        }
    }

    private static Map<String, ThemeDefinition> themes() throws Exception {
        Map<String, ThemeDefinition> out = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(DATA.resolve("kingdom_themes"))) {
            for (Path p : files.sorted().toList()) {
                String id = p.getFileName().toString().replace(".json", "");
                out.put(id, ThemeDefinition.fromJson(id, read(p)));
            }
        }
        return out;
    }

    @Test
    void rotationRoundTrips() {
        for (int rot = 0; rot < 4; rot++) {
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 3; z++) {
                    int[] o = ModuleShape.rotate(x, z, 5, 3, rot);
                    assertTrue(o[0] >= 0 && o[0] < ModuleShape.width(5, 3, rot), "x in footprint");
                    assertTrue(o[1] >= 0 && o[1] < ModuleShape.depth(5, 3, rot), "z in footprint");
                    assertArrayEquals(new int[] {x, z}, ModuleShape.unrotate(o[0], o[1], 5, 3, rot));
                }
            }
        }
    }

    @Test
    void quarterTurnPutsTheFrontOnTheWest() {
        // front edge is z = sizeZ - 1; one clockwise turn should move it to the west edge (x = 0)
        int[] o = ModuleShape.rotate(2, 2, 5, 3, 1);
        assertEquals(0, o[0]);
        // two turns: front faces north (z = 0)
        assertEquals(0, ModuleShape.rotate(2, 2, 5, 3, 2)[1]);
        // three turns: front faces east
        assertEquals(2, ModuleShape.rotate(2, 2, 5, 3, 3)[0]);
    }

    @Test
    void cellSnapUsesTheTargetChunk() {
        int[] s = ModuleShape.snap(ModuleDefinition.Snap.CELL, 16, 16, -5, 20, 1, 16);
        assertArrayEquals(new int[] {-16, 16, 1}, s);
    }

    @Test
    void edgeSnapRunsAlongTheNearestSideInsideTheCell() {
        // near the north side of chunk (0,0): wall runs along x at z 0..2, front facing south into the cell
        assertArrayEquals(new int[] {0, 0, 0}, ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 3, 7, 1, 0, 16));
        // near the south side
        assertArrayEquals(new int[] {0, 13, 2}, ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 3, 7, 14, 0, 16));
        // near the east side: turned to run along z at x 13..15, front facing west
        assertArrayEquals(new int[] {13, 0, 1}, ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 3, 15, 8, 0, 16));
        // near the west side
        assertArrayEquals(new int[] {0, 0, 3}, ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 3, 0, 8, 0, 16));
        // flipped faces out
        assertEquals(2, ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 3, 7, 1, 2, 16)[2]);
        // footprints stay inside the cell
        for (int[] t : new int[][] {{7, 1}, {7, 14}, {15, 8}, {0, 8}}) {
            int[] s = ModuleShape.snap(ModuleDefinition.Snap.EDGE, 16, 7, t[0], t[1], 0, 16);
            int w = ModuleShape.width(16, 7, s[2]);
            int d = ModuleShape.depth(16, 7, s[2]);
            assertTrue(s[0] >= 0 && s[0] + w <= 16 && s[1] >= 0 && s[1] + d <= 16, "inside the cell");
        }
    }

    @Test
    void cornerSnapUsesTheNearestCornerOfTheCell() {
        assertArrayEquals(new int[] {9, 9, 0}, ModuleShape.snap(ModuleDefinition.Snap.CORNER, 7, 7, 14, 12, 0, 16));
        assertArrayEquals(new int[] {0, 9, 0}, ModuleShape.snap(ModuleDefinition.Snap.CORNER, 7, 7, 2, 12, 0, 16));
    }

    @Test
    void themeResolveMergesStates() {
        ThemeDefinition t = new ThemeDefinition("x", "X", 0, "gable", "", "", Map.of(
                "ROOF_STAIRS", "minecraft:deepslate_tile_stairs", "MAGIC", "minecraft:copper_bulb[lit=true]"));
        assertEquals("minecraft:deepslate_tile_stairs[facing=north,half=bottom]", t.resolve("ROOF_STAIRS[facing=north,half=bottom]"));
        assertEquals("minecraft:copper_bulb[lit=true]", t.resolve("MAGIC"));
        assertEquals("minecraft:copper_bulb[lit=false]", t.resolve("MAGIC[lit=false]"));
        assertEquals("minecraft:anvil[facing=east]", t.resolve("minecraft:anvil[facing=east]"));
        assertNull(t.resolve("NOPE"));
        assertEquals("minecraft:copper_bulb", t.blockOf("MAGIC"));
    }

    @Test
    void everyModuleLoadsAndEveryThemeHasItsRoles() throws Exception {
        Map<String, ThemeDefinition> themes = themes();
        assertEquals(Set.of("stone", "dread", "sylvan", "dwarven", "arcane"), themes.keySet());
        Set<String> styles = new HashSet<>();
        themes.values().forEach(t -> styles.add(t.roof()));
        int modules = 0;
        try (Stream<Path> files = Files.list(DATA.resolve("kingdom_modules"))) {
            for (Path p : files.sorted().toList()) {
                String id = p.getFileName().toString().replace(".json", "");
                ModuleDefinition m = ModuleDefinition.fromJson(id, read(p));
                modules++;
                int levels = m.isCore() ? KingdomTiers.NAMES.size() : 3;
                assertEquals(levels, m.maxLevel(), id + " has " + levels + " levels");
                assertEquals(levels, m.costs().size(), id + " has " + levels + " costs");
                for (int l = 1; l <= levels; l++) {
                    for (ThemeDefinition t : themes.values()) {
                        ModuleDefinition.Shape s = m.level(l).shape(t.roof());
                        assertTrue(s.count() > 0, id + " level " + l + " is not empty");
                        for (String token : s.palette()) {
                            assertNotNull(t.resolve(token), id + ": theme " + t.id() + " has no block for " + token);
                        }
                    }
                    for (String mat : m.cost(l).materials().keySet()) {
                        for (ThemeDefinition t : themes.values()) assertNotNull(t.blockOf(mat), id + " material " + mat);
                    }
                }
                if (!m.themeOnly().isEmpty()) assertTrue(themes.containsKey(m.themeOnly()), id + " theme_only");
                if (m.snap() == ModuleDefinition.Snap.CELL) {
                    assertEquals(0, m.sizeX() % 16, id + " fills whole cells");
                    assertEquals(0, m.sizeZ() % 16, id + " fills whole cells");
                }
            }
        }
        assertTrue(modules >= 30, "about 40 modules");
        assertTrue(styles.containsAll(Set.of("gable", "spire", "curve", "flat", "dome")));
    }

    @Test
    void keepHoldsTheHeart() throws Exception {
        ModuleDefinition keep = ModuleDefinition.fromJson("keep", read(DATA.resolve("kingdom_modules/keep.json")));
        assertTrue(keep.isCore());
        assertEquals(KingdomTiers.NAMES.size(), keep.maxLevel(), "one Keep level per tier");
        for (int t = 0; t < KingdomTiers.NAMES.size(); t++) assertEquals(t + 1, KingdomSettings.DEFAULTS.keepLevel(t));
        for (int l = 1; l <= keep.maxLevel(); l++) {
            int[] h = keep.level(l).marks().get("heart");
            assertNotNull(h);
            assertEquals("HEART", keep.level(l).shape("gable").at(h[0], h[1], h[2]));
        }
    }

    @Test
    void settingsLevelsFollowTiers() {
        KingdomSettings s = KingdomSettings.DEFAULTS;
        assertEquals(1, s.maxLevelAt(0));
        assertEquals(1, s.maxLevelAt(1));
        assertEquals(2, s.maxLevelAt(2));
        assertEquals(3, s.maxLevelAt(4));
        assertEquals("lich", s.bossFor(1));
        assertEquals(1.0, s.refundShare(3));
        assertEquals(0.5, s.refundShare(30));
    }

    @Test
    void kingdomBuildingCostsCoinsOnly() throws Exception {
        // person's call 2026-12-18: buildings, upgrades and tier-ups cost clan coins and nothing else (gems maybe later, Draft)
        try (Stream<Path> files = Files.list(DATA.resolve("kingdom_modules"))) {
            for (Path p : files.sorted().toList()) {
                String id = p.getFileName().toString().replace(".json", "");
                ModuleDefinition m = ModuleDefinition.fromJson(id, read(p));
                for (int l = 1; l <= m.maxLevel(); l++) {
                    assertTrue(m.cost(l).materials().isEmpty(), id + " level " + l + " asks for materials " + m.cost(l).materials());
                    if (!id.equals("keep")) assertTrue(m.cost(l).coins() > 0, id + " level " + l + " should cost coins");
                }
            }
        }
        KingdomSettings k = KingdomSettings.fromJson("kingdom", read(DATA.resolve("kingdom_settings/kingdom.json")));
        for (int tier = 1; tier <= 5; tier++) {
            assertTrue(k.materialsFor(tier).isEmpty(), "tier " + tier + " asks for materials " + k.materialsFor(tier));
            assertTrue(k.coinsFor(tier) > 0, "tier " + tier + " should cost coins");
        }
        assertTrue(KingdomSettings.DEFAULTS.tierMaterials().stream().allMatch(Map::isEmpty));
    }

    @Test
    void coinsComeFromTheBankThenTheBuilder() {
        assertArrayEquals(new long[] {125, 0}, KingdomCosts.splitCoins(125, 500, 0));
        assertArrayEquals(new long[] {80, 45}, KingdomCosts.splitCoins(125, 80, 50));
        assertArrayEquals(new long[] {0, 125}, KingdomCosts.splitCoins(125, 0, 125));
        assertNull(KingdomCosts.splitCoins(125, 80, 44));
        assertArrayEquals(new long[] {0, 0}, KingdomCosts.splitCoins(0, 0, 0));
    }

    @Test
    void costsComeFromStockFirst() {
        Map<String, Integer> stock = new HashMap<>(Map.of("a", 5, "b", 1));
        Map<String, Integer> need = Map.of("a", 3, "b", 4);
        assertEquals(Map.of("b", 1), KingdomCosts.missing(need, stock, Map.of("b", 2)));
        assertTrue(KingdomCosts.missing(need, stock, Map.of("b", 3)).isEmpty());
        Map<String, Integer> fromPlayer = KingdomCosts.take(need, stock);
        assertEquals(Map.of("b", 3), fromPlayer);
        assertEquals(Map.of("a", 2), stock);
        KingdomCosts.refund(Map.of("a", 3), stock, 0.5);
        assertEquals(3, stock.get("a"));
    }

    // ---- windows (play test 2026-12-18: "Stop doing this with windows": a pane right beside the Keep's door)

    private static final Set<String> SOLID_ROLES = Set.of("WALL", "WALL2", "BEAM", "TRIM", "FOUNDATION", "PALISADE", "ACCENT",
            "ACCENT2", "ROOF", "ROOF2", "CHIMNEY", "CRYSTAL_BLOCK", "STATUE", "TREE_LOG", "FLOOR", "PATH", "GRASS", "HEDGE",
            "TREE_LEAVES", "MAGIC");
    private static final String[] NOT_SOLID = {"pane", "bars", "fence", "door", "stairs", "slab", "trapdoor", "carpet", "lantern",
            "torch", "candle", "chain", "button", "sign", "banner", "_wall", "ladder", "rail", "flower", "sapling", "campfire", "bed",
            "rod", "head", "skull", "pot", "air", "glass"};

    private static String role(String token) {
        return token == null ? null : token.split("\\[")[0];
    }

    private static boolean solid(String token) {
        String r = role(token);
        if (r == null || r.equals("AIR")) return false;
        if (r.startsWith("minecraft:")) {
            for (String k : NOT_SOLID) if (r.contains(k)) return false;
            return true;
        }
        return SOLID_ROLES.contains(r);
    }

    private static boolean window(String token) {
        return "WINDOW".equals(role(token));
    }

    @Test
    void windowsSitFlushInStraightWallsAwayFromDoors() throws Exception {
        java.util.List<String> bad = new java.util.ArrayList<>();
        try (Stream<Path> files = Files.list(DATA.resolve("kingdom_modules"))) {
            for (Path p : files.sorted().toList()) {
                String id = p.getFileName().toString().replace(".json", "");
                ModuleDefinition m = ModuleDefinition.fromJson(id, read(p));
                for (int l = 1; l <= m.maxLevel(); l++) {
                    for (String style : Set.of("gable", "spire", "curve", "flat", "dome")) {
                        ModuleDefinition.Shape s = m.level(l).shape(style);
                        int lvl = l;
                        s.forEach((x, y, z, t) -> {
                            if (!window(t)) return;
                            for (int dx = -1; dx <= 1; dx++)
                                for (int dy = -1; dy <= 1; dy++)
                                    for (int dz = -1; dz <= 1; dz++)
                                        if ("DOOR".equals(role(s.at(x + dx, y + dy, z + dz)))) {
                                            bad.add(id + " L" + lvl + " " + style + " window beside a door at " + x + " " + y + " " + z);
                                            return;
                                        }
                            java.util.function.BiFunction<Integer, Integer, Boolean> held =
                                    (a, b) -> solid(s.at(a, y, b)) || window(s.at(a, y, b));
                            boolean alongX = held.apply(x - 1, z) && held.apply(x + 1, z);
                            boolean alongZ = held.apply(x, z - 1) && held.apply(x, z + 1);
                            boolean openZ = !solid(s.at(x, y, z - 1)) && !solid(s.at(x, y, z + 1));
                            boolean openX = !solid(s.at(x - 1, y, z)) && !solid(s.at(x + 1, y, z));
                            if (!((alongX && openZ) || (alongZ && openX)))
                                bad.add(id + " L" + lvl + " " + style + " window not flush in a straight wall at " + x + " " + y + " " + z);
                        });
                    }
                }
            }
        }
        assertTrue(bad.isEmpty(), bad.size() + " badly placed windows, e.g. " + bad.subList(0, Math.min(5, bad.size())));
    }
}
