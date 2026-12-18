package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One clan kingdom module (a building, wall, tower or decor piece) from data/kingdom_core/kingdom_modules,
 * written by tools/kingdom/modules.py. Blocks are stored as ROLES (WALL, ROOF, ...) that each theme maps to
 * real blocks, so one shape serves every theme. Plain Java so it can be unit tested.
 *
 * @param sizeX     footprint width in blocks (before rotation)
 * @param sizeZ     footprint depth in blocks; the front (door) is the +z edge
 * @param tier      kingdom tier (0 Camp ... 5 Crown) that unlocks it
 * @param kind      core, building, edge or decor
 * @param themeOnly a theme id if only that theme can build it (signature buildings), else empty
 */
public record ModuleDefinition(String id, String name, String about, Snap snap, int order, int tier, String kind,
                               int sizeX, int sizeZ, Map<String, String> themeNames, List<Cost> costs,
                               List<Level> levels, String themeOnly) {
    public static final int MAX_LEVEL = 3;
    /** Character in a layer string meaning "leave the world block alone". */
    public static final char UNTOUCHED = '.';
    /** The characters used for palette entries, in order (must match tools/kingdom/modules.py). */
    public static final String ALPHABET = alphabet();

    /** How the module lines up with the kingdom grid. */
    public enum Snap {
        /** Fills whole cells (chunks). */
        CELL,
        /** Sits on a cell border (walls, roads, gatehouses). */
        EDGE,
        /** Sits on a cell corner (towers). */
        CORNER,
        /** Anywhere (decor). */
        FREE
    }

    public record Cost(long coins, Map<String, Integer> materials) {}

    /** One level (I, II or III): its shapes per roof style, plus marked spots (door, station, heart) and NPC spots. */
    public record Level(Map<String, Shape> shapes, Map<String, int[]> marks, Map<String, int[]> npcs) {
        /** The shape for a theme's roof style ("any" if the level looks the same in every style). */
        public Shape shape(String roofStyle) {
            Shape s = shapes.get("any");
            if (s == null) s = shapes.get(roofStyle);
            if (s == null) s = shapes.get("gable");
            if (s == null) s = shapes.values().iterator().next();
            return s;
        }
    }

    /** A block grid: palette of role tokens and one byte per block (-1 = leave alone). Indexed [y][z][x]. */
    public static final class Shape {
        private final int sizeX;
        private final int sizeZ;
        private final int height;
        private final List<String> palette;
        private final byte[] cells;

        public Shape(int sizeX, int sizeZ, int height, List<String> palette, byte[] cells) {
            this.sizeX = sizeX;
            this.sizeZ = sizeZ;
            this.height = height;
            this.palette = palette;
            this.cells = cells;
        }

        public int height() { return height; }
        public List<String> palette() { return palette; }

        /** The role token at x y z, or null if the shape leaves that block alone. */
        public String at(int x, int y, int z) {
            if (x < 0 || z < 0 || y < 0 || x >= sizeX || z >= sizeZ || y >= height) return null;
            int i = cells[(y * sizeZ + z) * sizeX + x];
            return i < 0 ? null : palette.get(i);
        }

        public interface Visitor {
            void accept(int x, int y, int z, String token);
        }

        /** Every block the shape sets, bottom layer first. */
        public void forEach(Visitor v) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    for (int x = 0; x < sizeX; x++) {
                        int i = cells[(y * sizeZ + z) * sizeX + x];
                        if (i >= 0) v.accept(x, y, z, palette.get(i));
                    }
                }
            }
        }

        /** A fingerprint of this shape's blocks, to notice when an update changed a blueprint. Never 0. */
        public int stamp() {
            int h = 31 * palette.hashCode() + java.util.Arrays.hashCode(cells);
            h = 31 * h + sizeX * 7919 + sizeZ;
            return h == 0 ? 1 : h;
        }

        public int count() {
            int n = 0;
            for (byte b : cells) if (b >= 0) n++;
            return n;
        }

        public static Shape fromJson(JsonObject o, int sizeX, int sizeZ) {
            List<String> palette = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("palette")) palette.add(e.getAsString());
            JsonArray layers = o.getAsJsonArray("layers");
            int height = layers.size();
            byte[] cells = new byte[height * sizeZ * sizeX];
            java.util.Arrays.fill(cells, (byte) -1);
            for (int y = 0; y < height; y++) {
                String[] rows = layers.get(y).getAsString().split("\\|", -1);
                if (rows.length != sizeZ) throw new IllegalArgumentException("layer " + y + " has " + rows.length + " rows, expected " + sizeZ);
                for (int z = 0; z < sizeZ; z++) {
                    String row = rows[z];
                    if (row.length() != sizeX) throw new IllegalArgumentException("layer " + y + " row " + z + " is " + row.length() + " long, expected " + sizeX);
                    for (int x = 0; x < sizeX; x++) {
                        char c = row.charAt(x);
                        if (c == UNTOUCHED) continue;
                        int idx = ALPHABET.indexOf(c);
                        if (idx < 0 || idx >= palette.size()) throw new IllegalArgumentException("bad block code '" + c + "'");
                        cells[(y * sizeZ + z) * sizeX + x] = (byte) idx;
                    }
                }
            }
            return new Shape(sizeX, sizeZ, height, Collections.unmodifiableList(palette), cells);
        }
    }

    private static String alphabet() {
        StringBuilder b = new StringBuilder();
        String all = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!#$%&()*+,-/:;<=>?@[]^_`{}~";
        for (char c : all.toCharArray()) if (c != UNTOUCHED) b.append(c);
        return b.toString();
    }

    /** Display name in a theme ("Hellforge" for a Dread Forge). */
    public String nameIn(String theme) {
        String n = themeNames.get(theme);
        return n == null || n.isEmpty() ? name : n;
    }

    public Cost cost(int level) {
        if (costs.isEmpty()) return new Cost(0, Map.of());
        return costs.get(Math.max(0, Math.min(costs.size() - 1, level - 1)));
    }

    public Level level(int level) {
        return levels.get(Math.max(0, Math.min(levels.size() - 1, level - 1)));
    }

    public int maxLevel() {
        return levels.size();
    }

    public boolean isCore() {
        return kind.equals("core");
    }

    public boolean isDecor() {
        return kind.equals("decor");
    }

    public static ModuleDefinition fromJson(String id, JsonObject json) {
        Snap snap = Snap.valueOf(json.get("snap").getAsString().toUpperCase(Locale.ROOT));
        JsonArray size = json.getAsJsonArray("size");
        int sx = size.get(0).getAsInt();
        int sz = size.get(1).getAsInt();
        Map<String, String> names = new LinkedHashMap<>();
        if (json.has("theme_names")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("theme_names").entrySet()) names.put(e.getKey(), e.getValue().getAsString());
        }
        List<Cost> costs = new ArrayList<>();
        if (json.has("costs")) {
            for (JsonElement e : json.getAsJsonArray("costs")) {
                JsonObject c = e.getAsJsonObject();
                Map<String, Integer> mats = new LinkedHashMap<>();
                if (c.has("materials")) {
                    for (Map.Entry<String, JsonElement> m : c.getAsJsonObject("materials").entrySet()) mats.put(m.getKey(), Math.max(0, m.getValue().getAsInt()));
                }
                costs.add(new Cost(Math.max(0, c.get("coins").getAsLong()), Collections.unmodifiableMap(mats)));
            }
        }
        List<Level> levels = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("levels")) {
            JsonObject l = e.getAsJsonObject();
            Map<String, Shape> shapes = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> s : l.getAsJsonObject("shapes").entrySet()) {
                shapes.put(s.getKey(), Shape.fromJson(s.getValue().getAsJsonObject(), sx, sz));
            }
            levels.add(new Level(Collections.unmodifiableMap(shapes), spots(l, "marks"), spots(l, "npcs")));
        }
        if (levels.isEmpty()) throw new IllegalArgumentException("module has no levels");
        return new ModuleDefinition(id,
                json.get("name").getAsString(),
                json.has("about") ? json.get("about").getAsString() : "",
                snap,
                json.has("order") ? json.get("order").getAsInt() : 0,
                Math.max(0, Math.min(KingdomTiers.MAX_TIER, json.get("tier").getAsInt())),
                json.has("kind") ? json.get("kind").getAsString() : "building",
                sx, sz, Collections.unmodifiableMap(names), Collections.unmodifiableList(costs),
                Collections.unmodifiableList(levels),
                json.has("theme_only") ? json.get("theme_only").getAsString() : "");
    }

    private static Map<String, int[]> spots(JsonObject level, String key) {
        Map<String, int[]> out = new LinkedHashMap<>();
        if (!level.has(key)) return out;
        for (Map.Entry<String, JsonElement> e : level.getAsJsonObject(key).entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            out.put(e.getKey(), new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()});
        }
        return Collections.unmodifiableMap(out);
    }
}
