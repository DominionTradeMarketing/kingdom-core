package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A coin shop, loaded from data/kingdom_core/kingdom_shops/&lt;id&gt;.json. All prices are Draft.
 * {@code npc} is the town NPC role that runs the shop (like "market_trader"); players must stand near it to buy.
 */
public record ShopDefinition(String id, String title, String npc, String greeting, List<Entry> entries, Buying buying) {

    /**
     * One thing for sale: {@code count} of {@code item} for {@code price} coins.
     * {@code potion} is set for potions, tipped arrows and the like (a potion id like "minecraft:healing").
     */
    public record Entry(String item, int count, int price, String potion, String category) {}

    /**
     * What a shop buys back from players (the "buys" block of the shop file; null when it buys nothing). All Draft.
     * Prices are coins EACH and may be fractions ("1/64" = one coin for a full stack), so really common things are
     * worth almost nothing. Keys starting with # are item tags. Plain Java, so it can be unit tested.
     *
     * @param prices       coins each, by item id
     * @param tagPrices    coins each, by item tag id (without the #), checked after {@code prices}, in file order
     * @param otherVanilla coins each for any other plain minecraft: item (0 = not bought)
     * @param gear         coins each for vanilla tools, armor and weapons no shop sells, by material prefix ("iron_")
     * @param shopPercent  for anything a town shop sells: this percent of the cheapest shop price (per item)
     * @param junk         item ids and #tags the "Sell junk" button takes
     * @param never        item ids and #tags never bought
     * @param buyback      how many recent sales a player can buy back
     */
    public record Buying(Map<String, Double> prices, Map<String, Double> tagPrices, double otherVanilla,
                         Map<String, Double> gear, int shopPercent, List<String> junk, List<String> never, int buyback) {

        public static Buying fromJson(String shopId, JsonObject json) {
            Map<String, Double> prices = new LinkedHashMap<>();
            Map<String, Double> tags = new LinkedHashMap<>();
            if (json.has("prices")) {
                for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("prices").entrySet()) {
                    if (e.getKey().startsWith("_")) continue;
                    double each = price(shopId, e.getKey(), e.getValue());
                    if (e.getKey().startsWith("#")) tags.put(e.getKey().substring(1), each);
                    else prices.put(e.getKey(), each);
                }
            }
            Map<String, Double> gear = new LinkedHashMap<>();
            if (json.has("gear")) {
                for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("gear").entrySet()) {
                    if (!e.getKey().startsWith("_")) gear.put(e.getKey(), price(shopId, e.getKey(), e.getValue()));
                }
            }
            double other = json.has("other_vanilla") ? price(shopId, "other_vanilla", json.get("other_vanilla")) : 0;
            int percent = json.has("shop_percent") ? json.get("shop_percent").getAsInt() : 20;
            if (percent < 0 || percent > 50) throw new IllegalArgumentException("Shop " + shopId + ": shop_percent must be 0 to 50");
            int buyback = json.has("buyback") ? json.get("buyback").getAsInt() : 12;
            return new Buying(Map.copyOf(prices), java.util.Collections.unmodifiableMap(tags), other, java.util.Collections.unmodifiableMap(gear),
                    percent, strings(json, "junk"), strings(json, "never"), Math.max(0, Math.min(buyback, 36)));
        }

        private static List<String> strings(JsonObject json, String key) {
            List<String> out = new ArrayList<>();
            if (json.has(key)) for (JsonElement e : json.getAsJsonArray(key)) out.add(e.getAsString());
            return List.copyOf(out);
        }

        /** Reads 3, 0.25 or "1/64". */
        public static double price(String shopId, String key, JsonElement value) {
            double v;
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                String s = value.getAsString().trim();
                int slash = s.indexOf('/');
                try {
                    v = slash < 0 ? Double.parseDouble(s)
                            : Double.parseDouble(s.substring(0, slash).trim()) / Double.parseDouble(s.substring(slash + 1).trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Shop " + shopId + ": bad price for " + key + ": " + s);
                }
            } else {
                v = value.getAsDouble();
            }
            if (!(v >= 0) || Double.isInfinite(v)) throw new IllegalArgumentException("Shop " + shopId + ": bad price for " + key);
            return v;
        }

        /** "1 coin per 64", "1 coin per 3", "2 coins each", "2.5 coins each". */
        public static String describe(double each) {
            if (each <= 0) return "worth nothing";
            if (each < 0.995) {
                long per = Math.round(1 / each);
                return "1 coin per " + per;
            }
            if (Math.abs(each - Math.round(each)) < 0.005) {
                long n = Math.round(each);
                return n + (n == 1 ? " coin each" : " coins each");
            }
            return String.format(Locale.ROOT, "%.1f coins each", each);
        }
    }

    public static ShopDefinition fromJson(String id, JsonObject json) {
        List<Entry> entries = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("items")) {
            JsonObject o = e.getAsJsonObject();
            int count = o.has("count") ? o.get("count").getAsInt() : 1;
            int price = o.get("price").getAsInt();
            if (count < 1 || count > 64) throw new IllegalArgumentException("Shop " + id + ": count must be 1 to 64");
            if (price < 0) throw new IllegalArgumentException("Shop " + id + ": price can't be negative");
            entries.add(new Entry(o.get("item").getAsString(), count, price,
                    QuestDefinition.string(o, "potion", ""), QuestDefinition.string(o, "category", "")));
        }
        if (entries.isEmpty()) throw new IllegalArgumentException("Shop " + id + " sells nothing");
        Buying buying = json.has("buys") && json.get("buys").isJsonObject() ? Buying.fromJson(id, json.getAsJsonObject("buys")) : null;
        return new ShopDefinition(id, QuestDefinition.string(json, "title", id), QuestDefinition.string(json, "npc", ""),
                QuestDefinition.string(json, "greeting", ""), List.copyOf(entries), buying);
    }

    /** The entry at {@code index}, or null if there isn't one. */
    public Entry entry(int index) {
        return index >= 0 && index < entries.size() ? entries.get(index) : null;
    }
}
