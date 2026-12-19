package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Legendary relics, from kingdom_settings/relics.json. Plain Java, so the rules can be unit tested. All numbers Draft.
 * <p>
 * One of each relic exists in the world and a player carries at most one. A relic rests at one site until a worthy
 * player passes its trial; it goes home when the holder gives it back or stays away too long.
 */
public record RelicSettings(int awayDays, double clueChance, int cluePity, int trialMinutes, Map<String, Relic> relics) {
    /** Clue pages per relic: the legend, the region, the exact place. */
    public static final int CLUES = 3;

    public enum TrialType { WORTHY, WAVES, OFFERING }

    /** One kind of guardian in a wave. {@code health} multiplies a named guardian's health (1 = as is). */
    public record Guardian(String id, int count, String name, double health) {}

    /**
     * What a worthy player does at the pedestal. {@code choice}: after the waves, pick the true cup. {@code storm}:
     * winning calls a thunderstorm, and the relic only comes free in it.
     */
    public record Trial(TrialType type, List<List<Guardian>> waves, List<String> offering, String offeringName, boolean choice, boolean storm) {}

    public record Relic(String id, String name, String boss, String bossName, int level, String site, int ringMin, int ringMax,
            List<String> biomes, boolean underground, String legend, String power, String how, Trial trial, Map<String, Double> numbers) {
        public String item() {
            return "kingdom_core:" + id;
        }

        public double num(String key, double fallback) {
            Double v = numbers.get(key);
            return v == null ? fallback : v;
        }

        /** Why a player can't try for this relic yet ("Beat the Naga first"), or null when they may. */
        public String lock(int playerLevel, java.util.Set<String> bossClears) {
            boolean bossOk = boss.isEmpty() || bossClears.contains(boss);
            boolean levelOk = playerLevel >= level;
            if (bossOk && levelOk) return null;
            if (!bossOk && !levelOk) return "Beat " + bossName + " and reach level " + level + " first";
            return bossOk ? "Reach level " + level + " first" : "Beat " + bossName + " first";
        }
    }

    public Relic relic(String id) {
        return relics.get(id);
    }

    /** How long a relic waits for an absent holder, in milliseconds. */
    public long awayMillis() {
        return awayDays * 24L * 60 * 60 * 1000;
    }

    /**
     * Does this cache give a clue? {@code roll} is 0..1; {@code misses} counts this player's caches since the last
     * clue, so the {@code cluePity}th cache in a row always pays.
     */
    public boolean clueDrops(double roll, int misses) {
        return misses + 1 >= cluePity || roll < clueChance;
    }

    /**
     * The clue the next cache should give: the next page of the first relic (in file order) this player may hunt and
     * hasn't fully tracked down. Null when there is nothing to learn right now.
     *
     * @param clues     pages this player already has, by relic id
     * @param available relics still resting at their site (a held relic gives no clues)
     */
    public Relic nextClue(int playerLevel, java.util.Set<String> bossClears, Map<String, Integer> clues, java.util.Set<String> available) {
        for (Relic r : relics.values()) {
            if (!available.contains(r.id()) || clues.getOrDefault(r.id(), 0) >= CLUES) continue;
            if (r.boss().isEmpty() || bossClears.contains(r.boss())) return r;
        }
        return null;
    }

    /** "north-east", "south" and so on, for a spot {@code dx} east and {@code dz} south of where you stand. */
    public static String compass(double dx, double dz) {
        if (Math.abs(dx) < 1 && Math.abs(dz) < 1) return "right here";
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        if (deg < 0) deg += 360;
        String[] names = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        return names[(int) Math.floor((deg + 22.5) / 45) % 8];
    }

    /** A distance rounded so a clue stays a clue: "about 1,200 blocks". */
    public static String roughly(double blocks) {
        long r = Math.max(100, Math.round(blocks / 100.0) * 100);
        return "about " + String.format(java.util.Locale.ROOT, "%,d", r) + " blocks";
    }

    public static RelicSettings fromJson(JsonObject json) {
        Map<String, Relic> relics = new LinkedHashMap<>();
        for (JsonElement el : json.getAsJsonArray("relics")) {
            JsonObject o = el.getAsJsonObject();
            String id = o.get("id").getAsString();
            if (!id.matches("[a-z_]+")) throw new IllegalArgumentException("Relic id " + id + " must be lower case letters and _");
            JsonArray ring = o.getAsJsonArray("ring");
            int min = ring.get(0).getAsInt(), max = ring.get(1).getAsInt();
            if (min < 0 || max < min) throw new IllegalArgumentException("Relic " + id + ": ring must be [min, max] with max >= min");
            List<String> biomes = strings(o.getAsJsonArray("biomes"));
            Map<String, Double> numbers = new LinkedHashMap<>();
            if (o.has("numbers")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("numbers").entrySet()) numbers.put(e.getKey(), e.getValue().getAsDouble());
            }
            Relic r = new Relic(id, o.get("name").getAsString(), str(o, "boss", ""), str(o, "boss_name", ""),
                    o.has("level") ? Math.max(1, o.get("level").getAsInt()) : 1, o.get("site").getAsString(), min, max, biomes,
                    o.has("underground") && o.get("underground").getAsBoolean(), o.get("legend").getAsString(),
                    o.get("power").getAsString(), o.get("how").getAsString(), trial(id, o.getAsJsonObject("trial")), Map.copyOf(numbers));
            if (relics.put(id, r) != null) throw new IllegalArgumentException("Relic " + id + " is listed twice");
        }
        if (relics.isEmpty()) throw new IllegalArgumentException("No relics");
        int away = json.has("away_days") ? json.get("away_days").getAsInt() : 14;
        if (away < 1) throw new IllegalArgumentException("away_days must be at least 1");
        double chance = json.has("clue_chance") ? json.get("clue_chance").getAsDouble() : 0.4;
        if (chance < 0 || chance > 1) throw new IllegalArgumentException("clue_chance is a share, 0 to 1");
        int pity = json.has("clue_pity") ? json.get("clue_pity").getAsInt() : 3;
        if (pity < 1) throw new IllegalArgumentException("clue_pity must be at least 1");
        int minutes = json.has("trial_minutes") ? Math.max(1, json.get("trial_minutes").getAsInt()) : 10;
        return new RelicSettings(away, chance, pity, minutes, java.util.Collections.unmodifiableMap(relics));
    }

    private static Trial trial(String id, JsonObject o) {
        TrialType type = TrialType.valueOf(o.get("type").getAsString().toUpperCase(java.util.Locale.ROOT));
        List<List<Guardian>> waves = new ArrayList<>();
        if (o.has("waves")) {
            for (JsonElement w : o.getAsJsonArray("waves")) {
                List<Guardian> wave = new ArrayList<>();
                for (JsonElement g : w.getAsJsonArray()) {
                    JsonObject go = g.getAsJsonObject();
                    int count = go.has("count") ? go.get("count").getAsInt() : 1;
                    double health = go.has("health") ? go.get("health").getAsDouble() : 1;
                    if (count < 1 || count > 8) throw new IllegalArgumentException("Relic " + id + ": a guardian count must be 1 to 8");
                    if (health < 1) throw new IllegalArgumentException("Relic " + id + ": guardian health multiplies, so at least 1");
                    wave.add(new Guardian(go.get("id").getAsString(), count, str(go, "name", ""), health));
                }
                if (wave.isEmpty()) throw new IllegalArgumentException("Relic " + id + ": an empty wave");
                waves.add(List.copyOf(wave));
            }
        }
        List<String> offering = o.has("offering") ? strings(o.getAsJsonArray("offering")) : List.of();
        if (type == TrialType.WAVES && waves.isEmpty()) throw new IllegalArgumentException("Relic " + id + ": a waves trial needs waves");
        if (type == TrialType.OFFERING && offering.isEmpty()) throw new IllegalArgumentException("Relic " + id + ": an offering trial needs items");
        return new Trial(type, List.copyOf(waves), offering, str(o, "offering_name", "an offering"),
                o.has("choice") && o.get("choice").getAsBoolean(), o.has("storm") && o.get("storm").getAsBoolean());
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) ? o.get(key).getAsString() : fallback;
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (JsonElement e : a) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
