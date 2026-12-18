package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * What kingdom buildings produce into the clan stock, from data/kingdom_core/kingdom_settings/production.json.
 * All Draft numbers.
 *
 * @param stockCap        most of any one item the stock holds before production of it stops
 * @param storehouseCap   stock cap with a Storehouse at level I, II, III (the best one counts)
 * @param pylonBonus      extra production share per Crystal Pylon in the kingdom
 * @param pylonBonusMax   the most the pylons can add together
 * @param maxHours        most hours of production caught up at once (after a long time with the server off)
 * @param modules         module id to, per level, item id to amount per hour
 * @param sell            goods no kingdom recipe needs, item id to clan coins each: the Steward sells them from the stock
 *                        into the clan bank as they come in, so Farms, Lumber Yards and the rest earn coins
 */
public record ProductionSettings(int stockCap, int[] storehouseCap, double pylonBonus, double pylonBonusMax, double maxHours,
                                 Map<String, List<Map<String, Double>>> modules, Map<String, Double> sell) {
    public static final ProductionSettings DEFAULTS = new ProductionSettings(512, new int[] {1024, 2048, 4096}, 0.1, 0.5, 48, Map.of(), Map.of());

    public static ProductionSettings fromJson(String id, JsonObject json) {
        Map<String, List<Map<String, Double>>> mods = new LinkedHashMap<>();
        if (json.has("modules")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("modules").entrySet()) {
                List<Map<String, Double>> levels = new ArrayList<>();
                for (JsonElement lv : e.getValue().getAsJsonArray()) {
                    Map<String, Double> rates = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonElement> r : lv.getAsJsonObject().entrySet()) {
                        double v = r.getValue().getAsDouble();
                        if (v > 0) rates.put(r.getKey(), v);
                    }
                    levels.add(Collections.unmodifiableMap(rates));
                }
                mods.put(e.getKey(), Collections.unmodifiableList(levels));
            }
        }
        Map<String, Double> sell = new LinkedHashMap<>();
        if (json.has("sell")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("sell").entrySet()) {
                double v = e.getValue().getAsDouble();
                if (v > 0) sell.put(e.getKey(), v);
            }
        }
        int[] caps = DEFAULTS.storehouseCap;
        if (json.has("storehouse_cap")) {
            var a = json.getAsJsonArray("storehouse_cap");
            caps = new int[a.size()];
            for (int i = 0; i < caps.length; i++) caps[i] = a.get(i).getAsInt();
        }
        return new ProductionSettings(
                json.has("stock_cap") ? Math.max(1, json.get("stock_cap").getAsInt()) : DEFAULTS.stockCap,
                caps,
                json.has("pylon_bonus") ? Math.max(0, json.get("pylon_bonus").getAsDouble()) : DEFAULTS.pylonBonus,
                json.has("pylon_bonus_max") ? Math.max(0, json.get("pylon_bonus_max").getAsDouble()) : DEFAULTS.pylonBonusMax,
                json.has("max_hours") ? Math.max(0, json.get("max_hours").getAsDouble()) : DEFAULTS.maxHours,
                Collections.unmodifiableMap(mods), Collections.unmodifiableMap(sell));
    }

    /**
     * Sells the goods in {@code stock} that have a price in {@code sell}, in whole coins only (leftover items wait for
     * the next batch). Takes the items out of the stock and returns the coins.
     */
    public static long sell(Map<String, Double> sell, Map<String, Integer> stock) {
        long coins = 0;
        for (Map.Entry<String, Double> e : sell.entrySet()) {
            int have = stock.getOrDefault(e.getKey(), 0);
            double price = e.getValue();
            if (have <= 0 || price <= 0) continue;
            long whole = (long) Math.floor(have * price + 1e-9);
            if (whole <= 0) continue;
            int used = (int) Math.min(have, Math.ceil(whole / price - 1e-9));
            coins += whole;
            if (have - used <= 0) stock.remove(e.getKey());
            else stock.put(e.getKey(), have - used);
        }
        return coins;
    }

    /** Coins an hour a module's sellable output brings in, given its per-hour rates. */
    public double coinsPerHour(Map<String, Double> perHour) {
        double c = 0;
        for (Map.Entry<String, Double> e : perHour.entrySet()) c += e.getValue() * sell.getOrDefault(e.getKey(), 0.0);
        return c;
    }

    /** Per hour output of a module at a level (1-based), or an empty map. */
    public Map<String, Double> rates(String module, int level) {
        List<Map<String, Double>> l = modules.get(module);
        if (l == null || l.isEmpty()) return Map.of();
        return l.get(Math.max(0, Math.min(level, l.size()) - 1));
    }

    /** Stock cap for a kingdom whose best Storehouse is at this level (0 = none). */
    public int cap(int storehouseLevel) {
        if (storehouseLevel <= 0 || storehouseCap.length == 0) return stockCap;
        return Math.max(stockCap, storehouseCap[Math.min(storehouseLevel, storehouseCap.length) - 1]);
    }

    /** Production share added by this many pylons. */
    public double bonus(int pylons) {
        return Math.min(pylonBonusMax, pylons * pylonBonus);
    }

    /**
     * Runs production for {@code hours}. Adds whole items to {@code stock} (up to {@code cap} of each) and keeps
     * the fractions in {@code carry}. Returns what was added.
     */
    public static Map<String, Integer> produce(Map<String, Double> perHour, double hours, double bonus,
                                               Map<String, Double> carry, Map<String, Integer> stock, int cap) {
        Map<String, Integer> added = new LinkedHashMap<>();
        if (hours <= 0) return added;
        for (Map.Entry<String, Double> e : perHour.entrySet()) {
            String item = e.getKey();
            int have = stock.getOrDefault(item, 0);
            if (have >= cap) {
                carry.remove(item);
                continue;
            }
            double total = carry.getOrDefault(item, 0.0) + e.getValue() * (1 + bonus) * hours;
            int whole = (int) Math.floor(total);
            int room = cap - have;
            if (whole >= room) {
                whole = room;
                carry.remove(item);
            } else {
                carry.put(item, total - whole);
            }
            if (whole > 0) {
                stock.put(item, have + whole);
                added.put(item, whole);
            }
        }
        return added;
    }
}
