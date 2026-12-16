package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Rune and ward numbers from data/kingdom_core/kingdom_settings/gear_magic.json. All Draft.
 * The rune and ward items themselves are fixed in code; this file only sets what they do.
 */
public record GearMagicSettings(Map<String, Rune> runes, Map<String, Ward> wards) {

    /**
     * @param attribute attribute id, e.g. minecraft:generic.max_health
     * @param amount    how much it adds
     * @param operation add_value, add_multiplied_base or add_multiplied_total
     * @param gear      "armor" (helmet, chestplate, leggings, boots) or "weapon" (anything else that takes damage)
     * @param about     one line for the tooltip and station screen
     */
    public record Rune(String attribute, double amount, String operation, String gear, String about) {}

    /**
     * @param minutes how long one drink lasts
     * @param blocks  effect ids it stops while active
     * @param thaw    also stops freezing in powder snow and from frost attacks
     * @param fire    also grants fire resistance for the same time
     * @param about   one line for the tooltip
     */
    public record Ward(int minutes, List<String> blocks, boolean thaw, boolean fire, String about) {}

    public static final GearMagicSettings DEFAULTS = new GearMagicSettings(Map.of(), Map.of());

    public static GearMagicSettings fromJson(String id, JsonObject json) {
        Map<String, Rune> runes = new LinkedHashMap<>();
        if (json.has("runes")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("runes").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                runes.put(e.getKey(), new Rune(o.get("attribute").getAsString(), o.get("amount").getAsDouble(),
                        o.has("operation") ? o.get("operation").getAsString() : "add_value",
                        o.has("gear") ? o.get("gear").getAsString() : "armor",
                        o.has("about") ? o.get("about").getAsString() : ""));
            }
        }
        Map<String, Ward> wards = new LinkedHashMap<>();
        if (json.has("wards")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("wards").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                List<String> blocks = new ArrayList<>();
                if (o.has("blocks")) for (JsonElement b : o.getAsJsonArray("blocks")) blocks.add(b.getAsString());
                wards.put(e.getKey(), new Ward(o.has("minutes") ? Math.max(1, o.get("minutes").getAsInt()) : 8,
                        Collections.unmodifiableList(blocks),
                        o.has("thaw") && o.get("thaw").getAsBoolean(),
                        o.has("fire") && o.get("fire").getAsBoolean(),
                        o.has("about") ? o.get("about").getAsString() : ""));
            }
        }
        return new GearMagicSettings(Collections.unmodifiableMap(runes), Collections.unmodifiableMap(wards));
    }
}
