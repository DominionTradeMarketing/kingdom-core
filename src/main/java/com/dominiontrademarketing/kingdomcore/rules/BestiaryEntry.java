package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A page in the bestiary (a gate boss, a rare boss or a world enemy), loaded from data/kingdom_core/kingdom_bestiary/&lt;id&gt;.json. Text is Draft.
 * {@code dungeon} links it to a boss dungeon (kingdom_dungeons/&lt;id&gt;.json); empty if the fight isn't built yet.
 * {@code kingBounty} is the one-time coin reward the King pays once a player has beaten it.
 */
public record BestiaryEntry(String id, String name, String entity, String icon, int order, String dungeon,
                            String where, String description, List<String> tips, List<String> drops, int kingBounty,
                            String category, int tier) {
    /** Twilight Forest bosses behind the boss gates. */
    public static final String BOSS = "boss";
    /** Rare roaming bosses (boss/RareBosses). */
    public static final String RARE = "rare";
    /** World enemies. */
    public static final String ENEMY = "enemy";

    public boolean isBoss() {
        return BOSS.equals(category);
    }

    public static BestiaryEntry fromJson(String id, JsonObject json) {
        return new BestiaryEntry(id,
                QuestDefinition.string(json, "name", id),
                QuestDefinition.string(json, "entity", ""),
                QuestDefinition.string(json, "icon", "minecraft:skeleton_skull"),
                json.has("order") ? json.get("order").getAsInt() : 100,
                QuestDefinition.string(json, "dungeon", ""),
                QuestDefinition.string(json, "where", ""),
                QuestDefinition.string(json, "description", ""),
                strings(json.getAsJsonArray("tips")),
                strings(json.getAsJsonArray("drops")),
                json.has("king_bounty") ? Math.max(0, json.get("king_bounty").getAsInt()) : 0,
                QuestDefinition.string(json, "category", BOSS),
                json.has("tier") ? json.get("tier").getAsInt() : 0);
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (JsonElement e : a) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
