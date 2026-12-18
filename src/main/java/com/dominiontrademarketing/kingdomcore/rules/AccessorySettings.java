package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Accessories (rings, amulet, charms) from data/kingdom_core/kingdom_settings/accessories.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 */
public record AccessorySettings(ClassRingCost classRing, Map<String, ClassRing> classRings, GemRing gemRing, Amulet amulet,
        Map<String, Charm> charms, Map<String, Double> charmValues) {

    public record ClassRingCost(int level, int silver, int coins, double boost) {}

    /** {@code cutSeconds}: 0 = no cut, -1 = make {@code cutSkill} ready at once; {@code cutSkill} "*" = every other skill. */
    public record ClassRing(String classId, String item, String gem, String trigger, String cutSkill, int cutSeconds,
            @Nullable String effect, int effectSeconds, int effectAmplifier, Set<String> boosted, String text) {}

    /** {@code coins[q]} for quality q (0 polished, 1 flawless, 2 royal). */
    public record GemRing(int silver, int[] coins, double statScale) {
        public int coins(int quality) {
            return coins[Math.max(0, Math.min(coins.length - 1, quality))];
        }
    }

    public record Amulet(String item, int makeCoins, int coinsPerTier, int parts, double healthPerTier, double damagePerTier) {}

    public record Charm(String id, String name, String npc, int coins, String text) {}

    /** Gem ring qualities, worst to best (rough gems are too plain for a ring). */
    public static final List<String> RING_QUALITIES = List.of("polished", "flawless", "royal");

    public double charm(String key, double fallback) {
        return charmValues.getOrDefault(key, fallback);
    }

    @Nullable
    public ClassRing classRingByItem(String item) {
        for (ClassRing r : classRings.values()) if (r.item().equals(item)) return r;
        return null;
    }

    private static int i(JsonObject o, String k, int d) {
        return o != null && o.has(k) ? o.get(k).getAsInt() : d;
    }

    private static double dbl(JsonObject o, String k, double d) {
        return o != null && o.has(k) ? o.get(k).getAsDouble() : d;
    }

    private static String s(JsonObject o, String k, String d) {
        return o != null && o.has(k) ? o.get(k).getAsString() : d;
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null;
    }

    public static AccessorySettings fromJson(JsonObject json) {
        JsonObject cr = obj(json, "class_ring");
        ClassRingCost cost = new ClassRingCost(i(cr, "level", 15), i(cr, "silver", 2), i(cr, "coins", 120), dbl(cr, "boost", 0.25));
        Map<String, ClassRing> rings = new LinkedHashMap<>();
        if (json.has("class_rings")) {
            for (JsonElement e : json.getAsJsonArray("class_rings")) {
                JsonObject o = e.getAsJsonObject();
                Set<String> boosted = new LinkedHashSet<>();
                if (o.has("boosted")) for (JsonElement b : o.getAsJsonArray("boosted")) boosted.add(b.getAsString());
                JsonObject eff = obj(o, "effect");
                ClassRing r = new ClassRing(s(o, "class", ""), s(o, "item", ""), s(o, "gem", ""), s(o, "trigger", ""),
                        s(o, "cut_skill", ""), i(o, "cut_seconds", 0), eff == null ? null : s(eff, "id", null), i(eff, "seconds", 0),
                        i(eff, "amplifier", 0), boosted, s(o, "text", ""));
                if (!r.classId().isEmpty()) rings.put(r.classId(), r);
            }
        }
        JsonObject gr = obj(json, "gem_ring");
        int[] coins = {30, 60, 150};
        if (gr != null && gr.has("coins")) {
            var arr = gr.getAsJsonArray("coins");
            coins = new int[arr.size()];
            for (int k = 0; k < arr.size(); k++) coins[k] = Math.max(0, arr.get(k).getAsInt());
        }
        GemRing gem = new GemRing(i(gr, "silver", 1), coins, dbl(gr, "stat_scale", 1.5));
        JsonObject am = obj(json, "amulet");
        Amulet amulet = new Amulet(s(am, "item", "kingdom_core:valor_amulet"), i(am, "make_coins", 50), i(am, "coins_per_tier", 40),
                i(am, "parts", 2), dbl(am, "health_per_tier", 1.0), dbl(am, "damage_per_tier", 0.01));
        Map<String, Charm> charms = new LinkedHashMap<>();
        if (json.has("charms")) {
            for (JsonElement e : json.getAsJsonArray("charms")) {
                JsonObject o = e.getAsJsonObject();
                Charm c = new Charm(s(o, "id", ""), s(o, "name", ""), s(o, "npc", ""), i(o, "coins", 150), s(o, "text", ""));
                if (!c.id().isEmpty()) charms.put(c.id(), c);
            }
        }
        Map<String, Double> values = new LinkedHashMap<>();
        JsonObject cv = obj(json, "charm_values");
        if (cv != null) for (var en : cv.entrySet()) values.put(en.getKey(), en.getValue().getAsDouble());
        return new AccessorySettings(cost, rings, gem, amulet, charms, values);
    }

    /** Problems a boot check should report (missing pieces), empty when fine. */
    public List<String> problems() {
        List<String> bad = new ArrayList<>();
        if (classRings.isEmpty()) bad.add("no class rings");
        if (charms.isEmpty()) bad.add("no charms");
        if (gemRing.coins().length != RING_QUALITIES.size()) bad.add("gem_ring.coins needs " + RING_QUALITIES.size() + " prices");
        return bad;
    }
}
