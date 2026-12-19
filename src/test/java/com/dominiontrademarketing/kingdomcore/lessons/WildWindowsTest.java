package com.dominiontrademarketing.kingdomcore.lessons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;

/**
 * The window rule (person 2026-12-18: "Stop doing this with windows, you do it a lot") for the wild sites
 * that {@code tools/wild/wild.py} builds. The town has the same check in {@code tools/town/town.py}
 * (check_windows). A glass pane must sit flush in a straight wall (wall or window on both sides along the
 * wall, open on at least one face) and never in or beside a door or door gap.
 */
class WildWindowsTest {
    private static final Path WILD = Path.of("src/main/resources/data/kingdom_core/structure/wild");

    /** Blocks that are not a full wall block (a pane next to one of these is not held by the wall). */
    private static final String[] NOT_FULL = {"stairs", "slab", "fence", "_wall", "pane", "door", "torch",
            "lantern", "carpet", "sign", "banner", "button", "ladder", "air", "leaves", "chain", "bars", "rod",
            "flower", "grass", "fern", "campfire", "bed", "chest", "barrel", "web", "vine", "candle", "pot",
            "plate", "head", "skull", "snow", "rail", "lever", "bell", "anvil", "cauldron", "hopper", "lectern"};

    @Test
    void wildSiteWindowsSitFlushAwayFromDoors() throws IOException {
        List<String> bad = new ArrayList<>();
        int panes = 0;
        List<Path> files;
        try (Stream<Path> s = Files.list(WILD)) {
            files = s.filter(p -> p.toString().endsWith(".nbt")).sorted().toList();
        }
        assertFalse(files.isEmpty(), "no wild structures found in " + WILD);
        for (Path file : files) {
            Map<Long, String> blocks = read(file);
            for (Map.Entry<Long, String> e : blocks.entrySet()) {
                if (!e.getValue().endsWith("glass_pane")) {
                    continue;
                }
                panes++;
                int[] p = unpack(e.getKey());
                String why = problem(blocks, p[0], p[1], p[2]);
                if (why != null) {
                    bad.add(file.getFileName() + " " + p[0] + " " + p[1] + " " + p[2] + ": " + why);
                }
            }
        }
        assertEquals(List.of(), bad, "windows that break the window rule (" + panes + " panes checked)");
    }

    private static String problem(Map<Long, String> w, int x, int y, int z) {
        int[][] axes = {{1, 0, 0, 1}, {0, 1, 1, 0}};
        boolean flush = false;
        for (int[] a : axes) {
            if (wallish(w, x + a[0], y, z + a[1]) && wallish(w, x - a[0], y, z - a[1])
                    && !(full(w, x + a[2], y, z + a[3]) && full(w, x - a[2], y, z - a[3]))) {
                flush = true;
                break;
            }
        }
        if (!flush) {
            return "not flush in a straight wall (in or beside a door gap, a corner, or jutting out)";
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    String b = at(w, x + dx, y + dy, z + dz);
                    if (b.contains("_door") && !b.contains("trapdoor")) {
                        return "beside a door";
                    }
                }
            }
        }
        return null;
    }

    private static boolean full(Map<Long, String> w, int x, int y, int z) {
        String b = at(w, x, y, z);
        for (String k : NOT_FULL) {
            if (b.contains(k)) {
                return false;
            }
        }
        return true;
    }

    private static boolean wallish(Map<Long, String> w, int x, int y, int z) {
        return full(w, x, y, z) || at(w, x, y, z).endsWith("glass_pane");
    }

    private static String at(Map<Long, String> w, int x, int y, int z) {
        return w.getOrDefault(pack(x, y, z), "air");
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF);
    }

    private static int[] unpack(long k) {
        return new int[] {(int) ((k >> 40) & 0xFFFFF), (int) ((k >> 20) & 0xFFFFF), (int) (k & 0xFFFFF)};
    }

    // ---- a small reader for gzipped structure NBT (palette + blocks), so the test needs no game classes

    @SuppressWarnings("unchecked")
    private static Map<Long, String> read(Path file) throws IOException {
        Map<String, Object> root;
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            DataInputStream d = new DataInputStream(in);
            int type = d.readUnsignedByte();
            d.readUTF();
            root = (Map<String, Object>) payload(d, type);
        }
        List<Object> palette = (List<Object>) root.get("palette");
        List<String> names = new ArrayList<>();
        for (Object o : palette) {
            String n = (String) ((Map<String, Object>) o).get("Name");
            names.add(n.substring(n.indexOf(':') + 1));
        }
        Map<Long, String> out = new HashMap<>();
        for (Object o : (List<Object>) root.get("blocks")) {
            Map<String, Object> b = (Map<String, Object>) o;
            List<Object> pos = (List<Object>) b.get("pos");
            out.put(pack((Integer) pos.get(0), (Integer) pos.get(1), (Integer) pos.get(2)),
                    names.get((Integer) b.get("state")));
        }
        return out;
    }

    private static Object payload(DataInputStream d, int type) throws IOException {
        switch (type) {
            case 1: return d.readByte();
            case 2: return d.readShort();
            case 3: return d.readInt();
            case 4: return d.readLong();
            case 5: return d.readFloat();
            case 6: return d.readDouble();
            case 7: { byte[] b = new byte[d.readInt()]; d.readFully(b); return b; }
            case 8: return d.readUTF();
            case 9: {
                int et = d.readUnsignedByte();
                int n = d.readInt();
                List<Object> l = new ArrayList<>(Math.max(n, 0));
                for (int i = 0; i < n; i++) {
                    l.add(payload(d, et));
                }
                return l;
            }
            case 10: {
                Map<String, Object> m = new LinkedHashMap<>();
                while (true) {
                    int t = d.readUnsignedByte();
                    if (t == 0) {
                        return m;
                    }
                    String k = d.readUTF();
                    m.put(k, payload(d, t));
                }
            }
            case 11: { int n = d.readInt(); int[] a = new int[n]; for (int i = 0; i < n; i++) a[i] = d.readInt(); return a; }
            case 12: { int n = d.readInt(); long[] a = new long[n]; for (int i = 0; i < n; i++) a[i] = d.readLong(); return a; }
            default: throw new IOException("bad NBT tag type " + type);
        }
    }
}
