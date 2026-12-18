package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Townsfolk chatter (Draft), from data/kingdom_core/kingdom_settings/chatter.json. A town villager near a player now
 * and then says a short line in a speech bubble over their head, the way passers-by in Skyrim's Whiterun or WoW's
 * Goldshire talk as you walk past: the weather, their trade, the time of day, and rumours that point at the player's
 * next boss ("the Naga ... about 400 blocks north-east of here"). Plain Java so it can be unit tested.
 *
 * @param radius               a villager this close to a player may speak
 * @param playerCooldownSeconds a player hears at most one line this often
 * @param villagerCooldownSeconds the same villager speaks at most this often
 * @param showSeconds          how long the bubble stays up
 * @param rumorChance          chance a line is a rumour about the player's next boss (when there is one)
 * @param general              lines for any time
 * @param times                lines for "morning", "day", "evening", "night"
 * @param rain                 lines while it rains
 * @param professions          lines per villager profession (vanilla id path, e.g. "farmer")
 * @param rumors               rumour lines: {boss}, {dir}, {dist}
 * @param done                 lines once every boss is beaten
 */
public record ChatterSettings(int radius, int playerCooldownSeconds, int villagerCooldownSeconds, int showSeconds,
        double rumorChance, List<String> general, Map<String, List<String>> times, List<String> rain,
        Map<String, List<String>> professions, List<String> rumors, List<String> done) {

    public static final ChatterSettings DEFAULTS = new ChatterSettings(6, 20, 45, 5, 0.3,
            List.of("Fine day in Valemark.", "Mind the horses, friend."), Map.of(), List.of(), Map.of(),
            List.of("They say the {boss} waits about {dist} blocks {dir} of here."), List.of());

    /** "morning", "day", "evening" or "night" for a day time (0 = sunrise, 24000 ticks a day). */
    public static String timeOf(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        if (t < 3000) return "morning";
        if (t < 11000) return "day";
        if (t < 13500) return "evening";
        return "night";
    }

    /** Eight-way compass word for a direction from (x, z) to (tx, tz). Minecraft: +x east, +z south. */
    public static String compass(double x, double z, double tx, double tz) {
        double deg = Math.toDegrees(Math.atan2(tx - x, -(tz - z)));    // 0 = north, 90 = east
        String[] dirs = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        return dirs[(int) Math.floorMod(Math.round(deg / 45.0), 8L)];
    }

    /**
     * One line for a villager to say.
     *
     * @param boss     the player's next boss's name, or null when there isn't one (or its gate isn't set up)
     * @param allDone  true once the player has beaten every boss
     */
    public String pick(Random r, String time, boolean raining, @Nullable String profession, @Nullable String boss,
            @Nullable String dir, int dist, String player, boolean allDone) {
        if (boss != null && dir != null && !rumors.isEmpty() && r.nextDouble() < rumorChance) {
            return fill(rumors.get(r.nextInt(rumors.size())), boss, dir, dist, player);
        }
        if (allDone && !done.isEmpty() && r.nextDouble() < rumorChance) {
            return fill(done.get(r.nextInt(done.size())), boss, dir, dist, player);
        }
        List<String> pool = new ArrayList<>(general);
        pool.addAll(times.getOrDefault(time, List.of()));
        if (raining) {
            // rain lines often, while it rains
            for (int i = 0; i < 3; i++) pool.addAll(rain);
        }
        if (profession != null) {
            // a villager talks shop about as often as about anything else
            List<String> shop = professions.getOrDefault(profession, List.of());
            for (int i = 0; i < 2; i++) pool.addAll(shop);
        }
        if (pool.isEmpty()) return "";
        return fill(pool.get(r.nextInt(pool.size())), boss, dir, dist, player);
    }

    static String fill(String line, @Nullable String boss, @Nullable String dir, int dist, String player) {
        return line.replace("{boss}", boss == null ? "guardian" : boss)
                .replace("{dir}", dir == null ? "out" : dir)
                .replace("{dist}", Integer.toString(Math.max(50, Math.round(dist / 50f) * 50)))
                .replace("{player}", player);
    }

    public static ChatterSettings fromJson(String id, JsonObject json) {
        Map<String, List<String>> times = new LinkedHashMap<>();
        if (json.has("times")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("times").entrySet()) {
                times.put(e.getKey(), strings(e.getValue().getAsJsonArray()));
            }
        }
        Map<String, List<String>> professions = new LinkedHashMap<>();
        if (json.has("professions")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("professions").entrySet()) {
                professions.put(e.getKey(), strings(e.getValue().getAsJsonArray()));
            }
        }
        return new ChatterSettings(
                json.has("radius") ? json.get("radius").getAsInt() : DEFAULTS.radius,
                json.has("player_cooldown_seconds") ? json.get("player_cooldown_seconds").getAsInt() : DEFAULTS.playerCooldownSeconds,
                json.has("villager_cooldown_seconds") ? json.get("villager_cooldown_seconds").getAsInt() : DEFAULTS.villagerCooldownSeconds,
                json.has("show_seconds") ? json.get("show_seconds").getAsInt() : DEFAULTS.showSeconds,
                json.has("rumor_chance") ? json.get("rumor_chance").getAsDouble() : DEFAULTS.rumorChance,
                json.has("general") ? strings(json.getAsJsonArray("general")) : DEFAULTS.general,
                Map.copyOf(times),
                json.has("rain") ? strings(json.getAsJsonArray("rain")) : List.of(),
                Map.copyOf(professions),
                json.has("rumors") ? strings(json.getAsJsonArray("rumors")) : DEFAULTS.rumors,
                json.has("done") ? strings(json.getAsJsonArray("done")) : List.of());
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : a) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
