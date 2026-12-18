package com.dominiontrademarketing.kingdomcore.mount;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Mount numbers from data/kingdom_core/kingdom_settings/mounts.json (all Draft).
 *
 * @param recallSeconds    how long a knocked-out mount rests at the Stable before it can be whistled again
 * @param leaveSeconds     a mount left alone this long goes home by itself (unless the player turned on "stay")
 * @param healCost         coins to revive a knocked-out mount right away (waiting is free)
 * @param maxDistance      a mount left further than this from its owner goes home
 * @param levelBlocks      blocks ridden to reach each level (index 0 = level 1, always 0)
 * @param levelSpeed       extra speed per level above 1 (0.015 = +1.5%)
 * @param levelHealth      extra health per level above 1
 * @param horseshoeCosts   coins for each horseshoe rank
 * @param horseshoeSpeed   extra speed per horseshoe rank (0.05 = +5%)
 * @param bardingCosts     coins for each barding rank
 * @param bardingArmor     armor per barding rank
 * @param saddlebagCosts   coins for each saddlebag rank (each rank adds a row of 9 slots)
 * @param roostLevel       Beast Roost level a clan needs before its members can ride the Roost's beast
 */
public record MountSettings(int recallSeconds, int leaveSeconds, int healCost, int maxDistance,
                            List<Integer> levelBlocks, double levelSpeed, double levelHealth,
                            List<Integer> horseshoeCosts, double horseshoeSpeed,
                            List<Integer> bardingCosts, double bardingArmor,
                            List<Integer> saddlebagCosts, int roostLevel) {
    public static final MountSettings DEFAULTS = new MountSettings(60, 3, 15, 64,
            List.of(0, 300, 800, 1500, 2500, 4000, 6000, 8500, 11500, 15000), 0.015, 2,
            List.of(150, 350, 700), 0.05,
            List.of(150, 350, 700), 2,
            List.of(100, 250, 500), 3);

    public static MountSettings fromJson(JsonObject o) {
        List<Integer> levels = ints(o, "level_blocks", DEFAULTS.levelBlocks());
        if (levels.isEmpty() || levels.get(0) != 0) {
            levels = new ArrayList<>(levels);
            levels.add(0, 0);
        }
        for (int i = 1; i < levels.size(); i++) {
            if (levels.get(i) <= levels.get(i - 1)) {
                levels = DEFAULTS.levelBlocks(); // must climb; a broken list falls back to the defaults
                break;
            }
        }
        JsonObject shoes = o.has("horseshoes") ? o.getAsJsonObject("horseshoes") : new JsonObject();
        JsonObject barding = o.has("barding") ? o.getAsJsonObject("barding") : new JsonObject();
        JsonObject bags = o.has("saddlebags") ? o.getAsJsonObject("saddlebags") : new JsonObject();
        List<Integer> bagCosts = ints(bags, "cost", DEFAULTS.saddlebagCosts());
        if (bagCosts.size() > 3) bagCosts = bagCosts.subList(0, 3); // a chest screen holds at most 3 rows here
        return new MountSettings(
                o.has("recall_seconds") ? Math.max(0, o.get("recall_seconds").getAsInt()) : DEFAULTS.recallSeconds(),
                o.has("leave_seconds") ? Math.max(1, o.get("leave_seconds").getAsInt()) : DEFAULTS.leaveSeconds(),
                o.has("heal_cost") ? Math.max(0, o.get("heal_cost").getAsInt()) : DEFAULTS.healCost(),
                o.has("max_distance") ? Math.max(16, o.get("max_distance").getAsInt()) : DEFAULTS.maxDistance(),
                List.copyOf(levels),
                num(o, "level_speed_bonus", DEFAULTS.levelSpeed(), 0, 0.1),
                num(o, "level_health_bonus", DEFAULTS.levelHealth(), 0, 10),
                ints(shoes, "cost", DEFAULTS.horseshoeCosts()),
                num(shoes, "speed_bonus", DEFAULTS.horseshoeSpeed(), 0, 0.3),
                ints(barding, "cost", DEFAULTS.bardingCosts()),
                num(barding, "armor_bonus", DEFAULTS.bardingArmor(), 0, 10),
                List.copyOf(bagCosts),
                o.has("roost_level") ? Math.max(1, o.get("roost_level").getAsInt()) : DEFAULTS.roostLevel());
    }

    public int maxLevel() {
        return levelBlocks.size();
    }

    private static List<Integer> ints(JsonObject o, String key, List<Integer> fallback) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return fallback;
        JsonArray a = o.getAsJsonArray(key);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) out.add(Math.max(0, a.get(i).getAsInt()));
        return out;
    }

    private static double num(JsonObject o, String key, double fallback, double min, double max) {
        return o.has(key) ? Math.max(min, Math.min(max, o.get(key).getAsDouble())) : fallback;
    }
}
