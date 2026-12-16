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
 */
public record ProductionSettings(int stockCap, int[] storehouseCap, double pylonBonus, double pylonBonusMax, double maxHours,
                                 Map<String, List<Map<String, Double>>> modules) {
    public static final ProductionSettings DEFAULTS = new ProductionSettings(512, new int[] {1024, 2048, 4096}, 0.1, 0.5, 48, Map.of());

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
                Collections.unmodifiableMap(mods));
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
