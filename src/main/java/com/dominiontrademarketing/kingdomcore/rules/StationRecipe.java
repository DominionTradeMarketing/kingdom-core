package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One kingdom crafting recipe from data/kingdom_core/kingdom_recipes/&lt;file&gt;.json ({"recipes": [...]}).
 * Recipes only work at a built kingdom station (Forge, Apothecary, Enchanter's Altar, a theme workshop).
 *
 * @param id       unique recipe id
 * @param stations module ids where it can be made
 * @param category tab in the station screen
 * @param level    lowest level of the station building
 * @param tier     lowest clan tier (0 = Camp)
 * @param inputs   item id to count, taken from the crafter's inventory and the clan stock
 * @param coins    personal coins it costs (usually 0)
 * @param output   item id made
 * @param count    how many are made
 * @param potion   potion id when the output is a vanilla potion item, else empty
 * @param about    one line shown under the name
 */
public record StationRecipe(String id, List<String> stations, String category, int level, int tier,
                            Map<String, Integer> inputs, long coins, String output, int count, String potion, String about) {

    /** Reads every recipe in one recipe file. */
    public static List<StationRecipe> listFromJson(String fileId, JsonObject json) {
        List<StationRecipe> out = new ArrayList<>();
        if (!json.has("recipes")) return out;
        for (JsonElement e : json.getAsJsonArray("recipes")) out.add(fromJson(e.getAsJsonObject()));
        return out;
    }

    public static StationRecipe fromJson(JsonObject o) {
        String output = o.get("output").getAsString();
        String id = o.has("id") ? o.get("id").getAsString() : output.substring(output.indexOf(':') + 1);
        List<String> stations = new ArrayList<>();
        if (o.has("stations")) for (JsonElement s : o.getAsJsonArray("stations")) stations.add(s.getAsString());
        else if (o.has("station")) stations.add(o.get("station").getAsString());
        if (stations.isEmpty()) throw new IllegalArgumentException("recipe " + id + " has no station");
        Map<String, Integer> inputs = new LinkedHashMap<>();
        if (o.has("inputs")) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("inputs").entrySet()) {
                int n = e.getValue().getAsInt();
                if (n > 0) inputs.put(e.getKey(), n);
            }
        }
        if (inputs.isEmpty()) throw new IllegalArgumentException("recipe " + id + " has no inputs");
        return new StationRecipe(id, Collections.unmodifiableList(stations),
                o.has("category") ? o.get("category").getAsString() : "",
                o.has("level") ? Math.max(1, o.get("level").getAsInt()) : 1,
                o.has("tier") ? Math.max(0, o.get("tier").getAsInt()) : 0,
                Collections.unmodifiableMap(inputs),
                o.has("coins") ? Math.max(0, o.get("coins").getAsLong()) : 0,
                output,
                o.has("count") ? Math.max(1, o.get("count").getAsInt()) : 1,
                o.has("potion") ? o.get("potion").getAsString() : "",
                o.has("about") ? o.get("about").getAsString() : "");
    }

    public boolean madeAt(String module) {
        return stations.contains(module);
    }

    /**
     * Why this recipe can't be made yet at a station of this level in a clan of this tier, or null when it can.
     * {@code tierName} turns a tier number into its name.
     */
    public String lockedReason(int stationLevel, int clanTier, java.util.function.IntFunction<String> tierName) {
        if (clanTier < tier) return "Needs the clan at " + tierName.apply(tier) + ".";
        if (stationLevel < level) return "Needs the building at level " + KingdomRomans.of(level) + ".";
        return null;
    }

    /** How many times the recipe can be made from these supplies (stock plus carried). */
    public int maxCrafts(Map<String, Integer> have) {
        int best = Integer.MAX_VALUE;
        for (Map.Entry<String, Integer> e : inputs.entrySet()) best = Math.min(best, have.getOrDefault(e.getKey(), 0) / e.getValue());
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    /** The inputs for {@code times} crafts. */
    public Map<String, Integer> inputsFor(int times) {
        Map<String, Integer> out = new LinkedHashMap<>();
        inputs.forEach((k, v) -> out.put(k, v * times));
        return out;
    }
}
