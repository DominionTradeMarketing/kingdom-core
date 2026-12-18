package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * Coin amounts, from data/kingdom_core/kingdom_settings/economy.json. All Draft numbers.
 * Boss and quest rewards live in each dungeon and quest file.
 */
public record EconomySettings(int mobKillCoins, int classSwitchCost, boolean firstClassFree, int[] tierCosts, int skillsPerTier) {
    public static final EconomySettings DEFAULTS = new EconomySettings(1, 100, true, new int[] {25, 75, 150, 300}, 2);

    public static EconomySettings fromJson(String id, JsonObject json) {
        return new EconomySettings(
                json.has("mob_kill_coins") ? Math.max(0, json.get("mob_kill_coins").getAsInt()) : DEFAULTS.mobKillCoins,
                json.has("class_switch_cost") ? Math.max(0, json.get("class_switch_cost").getAsInt()) : DEFAULTS.classSwitchCost,
                json.has("first_class_free") ? json.get("first_class_free").getAsBoolean() : DEFAULTS.firstClassFree,
                json.has("skill_tier_costs") ? tierCosts(json) : DEFAULTS.tierCosts,
                json.has("skills_to_open_next_tier") ? Math.max(0, json.get("skills_to_open_next_tier").getAsInt()) : DEFAULTS.skillsPerTier);
    }

    private static int[] tierCosts(JsonObject json) {
        var array = json.getAsJsonArray("skill_tier_costs");
        int[] costs = new int[array.size()];
        for (int i = 0; i < costs.length; i++) costs[i] = Math.max(0, array.get(i).getAsInt());
        return costs;
    }

    /** What it costs to take {@code chosen} when the player currently has {@code current} (empty for none). */
    public int classCost(String current, String chosen) {
        return classCost(current, chosen, false);
    }

    /**
     * Same, where {@code sameFamily} says the two are a base class and its spin-off (or two spin-offs of one base):
     * moving within a family is free (Draft 2026-12-18), since the shared skills come along.
     */
    public int classCost(String current, String chosen, boolean sameFamily) {
        if (current == null || current.isEmpty()) return firstClassFree ? 0 : classSwitchCost;
        if (current.equals(chosen) || sameFamily) return 0;
        return classSwitchCost;
    }
}
