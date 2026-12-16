package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * A companion loaded from data/<namespace>/kingdom_companions/<id>.json.
 * ability "heal": every interval, heals the owner and nearby players who are hurt.
 */
public record CompanionDefinition(
        String id,
        String name,
        String ability,
        float amount,
        int intervalSeconds,
        double radius,
        int recallSeconds,
        float maxHealth,
        String skin) {

    public static CompanionDefinition fromJson(String id, JsonObject json) {
        return new CompanionDefinition(
                id,
                QuestDefinition.string(json, "name", id),
                QuestDefinition.string(json, "ability", "none"),
                json.has("amount") ? json.get("amount").getAsFloat() : 0f,
                json.has("interval_seconds") ? Math.max(1, json.get("interval_seconds").getAsInt()) : 5,
                json.has("radius") ? json.get("radius").getAsDouble() : 8.0,
                json.has("recall_seconds") ? json.get("recall_seconds").getAsInt() : 60,
                json.has("max_health") ? json.get("max_health").getAsFloat() : 20f,
                QuestDefinition.string(json, "skin", "minecraft:textures/entity/player/wide/steve.png"));
    }
}
