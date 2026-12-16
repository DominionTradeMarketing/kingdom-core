package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A kingdom theme (Stone Castle, Dread, Sylvan, Dwarven Forge, Arcane) from data/kingdom_core/kingdom_themes.
 * Maps each block role used by the module shapes to a real block, and picks the roof style.
 *
 * @param roof  gable, spire, curve, flat or dome
 * @param roles role name (WALL, ROOF_STAIRS, ...) to a block id, optionally with block states like "minecraft:copper_bulb[lit=true]"
 */
public record ThemeDefinition(String id, String name, int order, String roof, String about, String icon, Map<String, String> roles) {

    public static ThemeDefinition fromJson(String id, JsonObject json) {
        Map<String, String> roles = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("roles").entrySet()) roles.put(e.getKey(), e.getValue().getAsString());
        return new ThemeDefinition(id,
                json.get("name").getAsString(),
                json.has("order") ? json.get("order").getAsInt() : 0,
                json.has("roof") ? json.get("roof").getAsString() : "gable",
                json.has("about") ? json.get("about").getAsString() : "",
                json.has("icon") ? json.get("icon").getAsString() : "minecraft:stone_bricks",
                Collections.unmodifiableMap(roles));
    }

    /**
     * Turns a module token into a block string. Literal blocks ("minecraft:anvil[facing=east]") pass through.
     * A role ("ROOF_STAIRS[facing=north,half=bottom]") becomes the theme's block, with the token's states added
     * on top of any states the theme gives. Returns null for an unknown role.
     */
    public String resolve(String token) {
        int bracket = token.indexOf('[');
        String head = bracket < 0 ? token : token.substring(0, bracket);
        String states = bracket < 0 ? "" : token.substring(bracket + 1, token.length() - 1);
        if (head.contains(":")) return token;
        String block = roles.get(head);
        if (block == null) return null;
        if (states.isEmpty()) return block;
        int b = block.indexOf('[');
        if (b < 0) return block + "[" + states + "]";
        Map<String, String> merged = parseStates(block.substring(b + 1, block.length() - 1));
        merged.putAll(parseStates(states));
        StringBuilder sb = new StringBuilder(block.substring(0, b)).append('[');
        boolean first = true;
        for (Map.Entry<String, String> e : merged.entrySet()) {
            if (!first) sb.append(',');
            sb.append(e.getKey()).append('=').append(e.getValue());
            first = false;
        }
        return sb.append(']').toString();
    }

    /** "facing=north,half=bottom" to a map, keeping order. */
    public static Map<String, String> parseStates(String states) {
        Map<String, String> out = new LinkedHashMap<>();
        if (states == null || states.isEmpty()) return out;
        for (String part : states.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0) out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return out;
    }

    /** The block id of a role, without states (for material costs), or the token itself if it is already a block id. */
    public String blockOf(String roleOrId) {
        if (roleOrId.contains(":")) return roleOrId;
        String block = roles.get(roleOrId);
        if (block == null) return null;
        int b = block.indexOf('[');
        return b < 0 ? block : block.substring(0, b);
    }
}
