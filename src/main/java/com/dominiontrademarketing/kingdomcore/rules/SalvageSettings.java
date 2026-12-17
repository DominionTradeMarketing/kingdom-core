package com.dominiontrademarketing.kingdomcore.rules;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Weapon salvage at the town Blacksmith, from data/kingdom_core/kingdom_settings/salvage.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 *
 * @param coins       coins paid per weapon, by roll rarity id
 * @param unrolled    coins for a weapon that has no roll yet
 * @param confirmFrom rarity id from which a single salvage asks "are you sure?" first
 * @param bulkUpTo    highest rarity id the "salvage all" button takes
 */
public record SalvageSettings(Map<String, Integer> coins, int unrolled, String confirmFrom, String bulkUpTo) {
    public static final SalvageSettings DEFAULTS = new SalvageSettings(defaults(), 4, "epic", "common");

    private static Map<String, Integer> defaults() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("common", 8);
        m.put("uncommon", 15);
        m.put("rare", 35);
        m.put("epic", 80);
        m.put("legendary", 200);
        return m;
    }

    public static SalvageSettings fromJson(String id, JsonObject json) {
        Map<String, Integer> coins = new LinkedHashMap<>(DEFAULTS.coins);
        if (json.has("coins") && json.get("coins").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("coins").entrySet()) {
                coins.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        return new SalvageSettings(Map.copyOf(coins),
                json.has("unrolled") ? Math.max(0, json.get("unrolled").getAsInt()) : DEFAULTS.unrolled,
                json.has("confirm_from") ? json.get("confirm_from").getAsString() : DEFAULTS.confirmFrom,
                json.has("bulk_up_to") ? json.get("bulk_up_to").getAsString() : DEFAULTS.bulkUpTo);
    }

    /** Coins for a weapon of this rarity ({@code null} or "" for an unrolled weapon). */
    public int price(String rarity) {
        if (rarity == null || rarity.isEmpty()) return unrolled;
        return coins.getOrDefault(rarity, unrolled);
    }
}
