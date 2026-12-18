package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Mining and gems, from data/kingdom_core/kingdom_settings/mining.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 *
 * @param gemPrices    coins the Jeweler pays for one gem, by quality id (rough, polished, flawless, royal)
 * @param prices       coins the Jeweler pays for one of any other item id (ores, ingots, vanilla gems)
 * @param cutCount     how many gems of one quality make one of the next
 * @param wantedCount  how many items are on the Jeweler's wanted list each day
 * @param wantedBonus  extra percent the Jeweler pays for wanted items
 * @param wantedPool   item ids the wanted list picks from
 * @param sellAll      item ids the "Sell all" button sells (the rest sell one row at a time, so nothing useful goes by accident)
 */
public record MiningSettings(Map<String, Integer> gemPrices, Map<String, Integer> prices, int cutCount, int wantedCount,
                             int wantedBonus, List<String> wantedPool, List<String> sellAll) {
    /** The six gems, in display order. */
    public static final List<String> GEMS = List.of("ruby", "sapphire", "topaz", "jade", "onyx", "moonstone");
    /** Gem qualities, worst to best. */
    public static final List<String> QUALITIES = List.of("rough", "polished", "flawless", "royal");

    public static final MiningSettings DEFAULTS = new MiningSettings(defaultGemPrices(), defaultPrices(), 3, 2, 50, defaultPool(), defaultSellAll());

    private static Map<String, Integer> defaultGemPrices() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("rough", 6);
        m.put("polished", 22);
        m.put("flawless", 75);
        m.put("royal", 260);
        return m;
    }

    private static Map<String, Integer> defaultPrices() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("kingdom_core:raw_silver", 4);
        m.put("kingdom_core:silver_ingot", 5);
        m.put("kingdom_core:raw_deepsteel", 9);
        m.put("kingdom_core:deepsteel_ingot", 11);
        m.put("minecraft:raw_iron", 1);
        m.put("minecraft:raw_copper", 1);
        m.put("minecraft:raw_gold", 2);
        m.put("minecraft:diamond", 15);
        m.put("minecraft:emerald", 10);
        return m;
    }

    private static List<String> defaultPool() {
        List<String> l = new ArrayList<>();
        for (String g : GEMS) l.add(gemId(g, "rough"));
        l.add("kingdom_core:raw_silver");
        l.add("kingdom_core:raw_deepsteel");
        l.add("minecraft:diamond");
        return List.copyOf(l);
    }

    private static List<String> defaultSellAll() {
        List<String> l = new ArrayList<>();
        for (String g : GEMS) l.add(gemId(g, "rough"));
        l.add("kingdom_core:raw_silver");
        l.add("kingdom_core:raw_deepsteel");
        return List.copyOf(l);
    }

    private static List<String> idList(JsonObject json, String key, List<String> fallback) {
        List<String> out = new ArrayList<>();
        if (json.has(key) && json.get(key).isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray(key)) {
                String item = e.getAsString();
                if (!out.contains(item)) out.add(item);
            }
        }
        return out.isEmpty() ? fallback : List.copyOf(out);
    }

    /** The item id of a gem of this quality, like kingdom_core:polished_ruby. */
    public static String gemId(String gem, String quality) {
        return "kingdom_core:" + quality + "_" + gem;
    }

    public static MiningSettings fromJson(String id, JsonObject json) {
        Map<String, Integer> gems = new LinkedHashMap<>(DEFAULTS.gemPrices);
        if (json.has("gem_prices") && json.get("gem_prices").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("gem_prices").entrySet()) {
                if (QUALITIES.contains(e.getKey())) gems.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        Map<String, Integer> prices = new LinkedHashMap<>(DEFAULTS.prices);
        if (json.has("prices") && json.get("prices").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("prices").entrySet()) {
                prices.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        List<String> pool = idList(json, "wanted_pool", DEFAULTS.wantedPool);
        int wanted = json.has("wanted_count") ? Math.max(0, json.get("wanted_count").getAsInt()) : DEFAULTS.wantedCount;
        return new MiningSettings(Map.copyOf(gems), Map.copyOf(prices),
                json.has("cut_count") ? Math.max(2, json.get("cut_count").getAsInt()) : DEFAULTS.cutCount,
                Math.min(wanted, pool.size()),
                json.has("wanted_bonus_percent") ? Math.max(0, json.get("wanted_bonus_percent").getAsInt()) : DEFAULTS.wantedBonus,
                pool, idList(json, "sell_all", DEFAULTS.sellAll));
    }

    /** The gem name ("ruby") and quality ("rough") of a gem item id, or null if it isn't one. */
    public static String[] parseGem(String itemId) {
        if (itemId == null || !itemId.startsWith("kingdom_core:")) return null;
        String path = itemId.substring("kingdom_core:".length());
        for (String q : QUALITIES) {
            if (!path.startsWith(q + "_")) continue;
            String gem = path.substring(q.length() + 1);
            if (GEMS.contains(gem)) return new String[] {gem, q};
        }
        return null;
    }

    /** The next quality up, or null for the best one. */
    public static String nextQuality(String quality) {
        int i = QUALITIES.indexOf(quality);
        return i < 0 || i + 1 >= QUALITIES.size() ? null : QUALITIES.get(i + 1);
    }

    /** Base coins for one of this item (no wanted bonus), or 0 if the Jeweler doesn't buy it. */
    public int basePrice(String itemId) {
        String[] gem = parseGem(itemId);
        if (gem != null) return gemPrices.getOrDefault(gem[1], 0);
        return prices.getOrDefault(itemId, 0);
    }

    /** Everything the Jeweler buys, gems first (by gem, then quality), then the other items. */
    public List<String> buys() {
        List<String> out = new ArrayList<>();
        for (String g : GEMS) for (String q : QUALITIES) if (basePrice(gemId(g, q)) > 0) out.add(gemId(g, q));
        for (Map.Entry<String, Integer> e : prices.entrySet()) if (e.getValue() > 0 && !out.contains(e.getKey())) out.add(e.getKey());
        return out;
    }

    /** The wanted list for a day: the same for everyone, no repeats. */
    public List<String> wanted(long day) {
        Random random = new Random(day * 0x2545F4914F6CDD1DL + 31);
        List<String> pool = new ArrayList<>(wantedPool);
        List<String> out = new ArrayList<>();
        while (out.size() < wantedCount && !pool.isEmpty()) out.add(pool.remove(random.nextInt(pool.size())));
        return out;
    }

    /** Coins for one of this item on that day (wanted items pay the bonus, rounded down). */
    public int price(String itemId, long day) {
        int base = basePrice(itemId);
        if (base <= 0) return 0;
        return wanted(day).contains(itemId) ? base * (100 + wantedBonus) / 100 : base;
    }
}
