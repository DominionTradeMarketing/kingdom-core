package com.dominiontrademarketing.kingdomcore.client.map;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.neoforged.fml.loading.FMLPaths;

/**
 * Client only: which marker types the player shows on the maps, switched in the world map's "Map key" panel (like the
 * map filters in ESO, WoW and Guild Wars 2). Saved in config/kingdom_core/map-markers.json, so it sticks between games.
 * Everything starts on.
 */
public final class MapPrefs {
    /** The rows of the Map key, in order: id, label. "names" is the place names, not an icon type. */
    public static final String[][] ROWS = {
            {"goal", "Quest target"},
            {"town", "Town"},
            {"building", "Town buildings"},
            {"gate", "Boss gates"},
            {"kingdom", "Kingdoms"},
            {"tower", "Watchtowers"},
            {"site", "Wild sites"},
            {"names", "Place names"},
    };

    private static final Map<String, Boolean> ON = new LinkedHashMap<>();
    private static boolean loaded;

    private MapPrefs() {}

    /** True if this marker type (a landmark kind, "goal" or "names") is shown. Other clans count as "kingdom". */
    public static boolean shown(String kind) {
        load();
        String key = kind.equals("clan") ? "kingdom" : kind;
        return ON.getOrDefault(key, true);
    }

    public static void toggle(String key) {
        load();
        ON.put(key, !ON.getOrDefault(key, true));
        save();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("kingdom_core").resolve("map-markers.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            for (String[] row : ROWS) {
                if (o.has(row[0])) ON.put(row[0], o.get(row[0]).getAsBoolean());
            }
        } catch (IOException | RuntimeException e) {
            KingdomCore.LOGGER.warn("Kingdom Core: couldn't read the map marker settings, showing everything", e);
        }
    }

    private static void save() {
        try {
            JsonObject o = new JsonObject();
            for (String[] row : ROWS) o.addProperty(row[0], ON.getOrDefault(row[0], true));
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, o.toString());
        } catch (IOException | RuntimeException e) {
            KingdomCore.LOGGER.warn("Kingdom Core: couldn't save the map marker settings", e);
        }
    }
}
