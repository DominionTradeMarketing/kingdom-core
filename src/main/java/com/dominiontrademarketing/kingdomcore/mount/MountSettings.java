package com.dominiontrademarketing.kingdomcore.mount;

import com.google.gson.JsonObject;

/**
 * Mount numbers from data/kingdom_core/kingdom_settings/mounts.json (all Draft).
 *
 * @param recallSeconds how long a knocked-out mount rests at the Stable before it can be whistled again
 * @param leaveSeconds  a mount left alone this long goes home by itself
 * @param healCost      coins the Stablemaster charges to patch up a knocked-out mount right away
 * @param maxDistance   a mount left further than this from its owner goes home
 */
public record MountSettings(int recallSeconds, int leaveSeconds, int healCost, int maxDistance) {
    public static final MountSettings DEFAULTS = new MountSettings(60, 20, 15, 64);

    public static MountSettings fromJson(JsonObject o) {
        return new MountSettings(
                o.has("recall_seconds") ? Math.max(0, o.get("recall_seconds").getAsInt()) : DEFAULTS.recallSeconds(),
                o.has("leave_seconds") ? Math.max(3, o.get("leave_seconds").getAsInt()) : DEFAULTS.leaveSeconds(),
                o.has("heal_cost") ? Math.max(0, o.get("heal_cost").getAsInt()) : DEFAULTS.healCost(),
                o.has("max_distance") ? Math.max(16, o.get("max_distance").getAsInt()) : DEFAULTS.maxDistance());
    }
}
