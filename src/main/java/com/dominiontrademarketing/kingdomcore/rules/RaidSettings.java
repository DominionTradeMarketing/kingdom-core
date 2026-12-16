package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Monster raids on clan kingdoms, from data/kingdom_core/kingdom_settings/raids.json. All Draft numbers. */
public record RaidSettings(double perWeek, int minOnline, int minTier, int warningSeconds, int timeLimitMinutes,
                           int waveGapSeconds, double heartReach, double lossShare, float guardDamage, double guardRange,
                           int guardIntervalTicks, long[] winCoins, int[] waves, double scalePerTier, Map<String, Raiders> raiders,
                           Map<String, String> guardians, double guardianHealth, int maxGuardians) {

    /**
     * The raiders a theme's kingdom draws: one wave's mobs, a captain for the last wave, and loot on a win.
     * The captain can get its own name, weapon and a health multiplier.
     */
    public record Raiders(String theme, String name, Map<String, Integer> wave, String captain, Map<String, Integer> loot,
                          String captainName, String captainHand, double captainHealth) {}

    public static final RaidSettings DEFAULTS = new RaidSettings(2, 2, 1, 120, 10, 15, 3, 0.1, 4, 32, 30,
            new long[] {0, 150, 250, 400, 600, 800}, new int[] {0, 2, 2, 3, 3, 4}, 0.5, Map.of(), Map.of(), 100, 4);

    public static RaidSettings fromJson(String id, JsonObject json) {
        RaidSettings d = DEFAULTS;
        Map<String, Raiders> raiders = new LinkedHashMap<>();
        if (json.has("raiders")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("raiders").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                raiders.put(e.getKey(), new Raiders(e.getKey(), o.has("name") ? o.get("name").getAsString() : e.getKey(),
                        counts(o, "wave"), o.has("captain") ? o.get("captain").getAsString() : "", counts(o, "loot"),
                        o.has("captain_name") ? o.get("captain_name").getAsString() : "",
                        o.has("captain_hand") ? o.get("captain_hand").getAsString() : "",
                        o.has("captain_health") ? Math.max(1, o.get("captain_health").getAsDouble()) : 1));
            }
        }
        Map<String, String> guardians = new LinkedHashMap<>();
        if (json.has("guardians")) for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("guardians").entrySet()) guardians.put(e.getKey(), e.getValue().getAsString());
        return new RaidSettings(
                num(json, "per_week", d.perWeek()), (int) num(json, "min_online", d.minOnline()), (int) num(json, "min_tier", d.minTier()),
                (int) num(json, "warning_seconds", d.warningSeconds()), (int) num(json, "time_limit_minutes", d.timeLimitMinutes()),
                (int) num(json, "wave_gap_seconds", d.waveGapSeconds()), num(json, "heart_reach", d.heartReach()),
                num(json, "loss_share", d.lossShare()), (float) num(json, "guard_damage", d.guardDamage()),
                num(json, "guard_range", d.guardRange()), (int) num(json, "guard_interval_ticks", d.guardIntervalTicks()),
                json.has("win_coins") ? longs(json.getAsJsonArray("win_coins")) : d.winCoins(),
                json.has("waves") ? ints(json.getAsJsonArray("waves")) : d.waves(),
                num(json, "scale_per_tier", d.scalePerTier()), Collections.unmodifiableMap(raiders),
                Collections.unmodifiableMap(guardians), num(json, "guardian_health", d.guardianHealth()),
                (int) num(json, "max_guardians", d.maxGuardians()));
    }

    private static double num(JsonObject o, String k, double fallback) {
        return o.has(k) ? o.get(k).getAsDouble() : fallback;
    }

    private static Map<String, Integer> counts(JsonObject o, String k) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (o.has(k)) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject(k).entrySet()) {
            int n = e.getValue().getAsInt();
            if (n > 0) out.put(e.getKey(), n);
        }
        return Collections.unmodifiableMap(out);
    }

    private static long[] longs(JsonArray a) {
        long[] out = new long[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsLong();
        return out;
    }

    private static int[] ints(JsonArray a) {
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsInt();
        return out;
    }

    /** A Statue's guardian health: more at higher Statue levels (+50% a level). */
    public double guardianHealth(int statueLevel) {
        return guardianHealth * (1 + 0.5 * Math.max(0, statueLevel - 1));
    }

    public String guardianName(String theme) {
        return guardians.getOrDefault(theme, "Guardian");
    }

    public long winCoins(int tier) {
        return winCoins.length == 0 ? 0 : winCoins[Math.max(0, Math.min(winCoins.length - 1, tier))];
    }

    public int waves(int tier) {
        return waves.length == 0 ? 1 : Math.max(1, waves[Math.max(0, Math.min(waves.length - 1, tier))]);
    }

    /** How many of a mob come in one wave at this tier (more at higher tiers, at least 1). */
    public int count(int base, int tier) {
        return Math.max(1, (int) Math.round(base * (1 + scalePerTier * Math.max(0, tier - 1))));
    }

    /** Raiders for a kingdom whose Keep is in this theme, or the first set if the theme has none. */
    public Raiders raidersFor(String theme) {
        Raiders r = raiders.get(theme);
        if (r != null || raiders.isEmpty()) return r;
        return raiders.values().iterator().next();
    }

    /** Real time (ms) between raids on average. */
    public long averageGapMillis() {
        return (long) (7 * 86_400_000L / Math.max(0.01, perWeek));
    }

    /**
     * When the next raid is due: the average gap scaled by {@code roll} (0..1 gives 0.5x..1.5x), so raids
     * don't come like clockwork.
     */
    public long nextRaidAt(long now, double roll) {
        return now + (long) (averageGapMillis() * (0.5 + Math.max(0, Math.min(1, roll))));
    }

    /** What raiders carry off from the stock on a loss: each item loses a share, rounded down. */
    public Map<String, Integer> losses(Map<String, Integer> stock) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : stock.entrySet()) {
            int n = (int) Math.floor(e.getValue() * lossShare);
            if (n > 0) out.put(e.getKey(), n);
        }
        return out;
    }
}
