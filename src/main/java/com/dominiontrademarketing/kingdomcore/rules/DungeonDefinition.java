package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * A boss dungeon loaded from data/<namespace>/kingdom_dungeons/<id>.json.
 */
public record DungeonDefinition(
        String id,
        String name,
        String boss,
        int tier,
        String requires,
        int arenaRadius,
        int lobbySeconds,
        int lootSeconds,
        int maxPlayers,
        String advancement,
        int coinReward) {

    public static DungeonDefinition fromJson(String id, JsonObject json) {
        DungeonDefinition def = new DungeonDefinition(
                id,
                QuestDefinition.string(json, "name", id),
                json.get("boss").getAsString(),
                json.has("tier") ? json.get("tier").getAsInt() : 0,
                QuestDefinition.string(json, "requires", ""),
                json.has("arena_radius") ? json.get("arena_radius").getAsInt() : 30,
                json.has("lobby_seconds") ? json.get("lobby_seconds").getAsInt() : 60,
                json.has("loot_seconds") ? json.get("loot_seconds").getAsInt() : 45,
                json.has("max_players") ? json.get("max_players").getAsInt() : 6,
                QuestDefinition.string(json, "advancement", ""),
                json.has("coin_reward") ? Math.max(0, json.get("coin_reward").getAsInt()) : 0);
        if (def.arenaRadius < 8 || def.arenaRadius > 60) throw new IllegalArgumentException("Dungeon " + id + ": arena_radius must be 8 to 60");
        if (def.maxPlayers < 1) throw new IllegalArgumentException("Dungeon " + id + ": max_players must be at least 1");
        return def;
    }
}
