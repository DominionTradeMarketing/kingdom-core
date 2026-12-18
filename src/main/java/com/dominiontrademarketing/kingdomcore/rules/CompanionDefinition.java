package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A companion loaded from data/<namespace>/kingdom_companions/<id>.json.
 *
 * <p>Every companion fights with a basic attack ({@code attack}: "melee" or "ranged", {@code attack_damage} every
 * {@code attack_seconds}) and has one role ability used every {@code interval_seconds} (amount is scaled by clan training):
 * "heal" is the Cleric's healer kit (quick heal of amount % of max health on anyone under 90% health, a big heal under 40%, a blessing at the start of a
 * fight that shields, regenerates and cleanses); "strength" and "resistance" give everyone near that effect at level
 * amount; "taunt" also pulls monsters near off you and your friends onto the companion; "lightning" strikes the nearest
 * monster in the fight for amount damage (no fire); "burst" leaps at the nearest monster in the fight for amount damage,
 * 40% to monsters next to it.
 *
 * <p>{@code role} and {@code summary} are what the player reads (menu, unlock message, HUD); {@code barks} are short lines
 * the companion says on the action bar ("call", "fight", "heal", "save", "bless", "taunt", "down").
 */
public record CompanionDefinition(
        String id,
        String name,
        String role,
        String summary,
        String ability,
        float amount,
        int intervalSeconds,
        double radius,
        int recallSeconds,
        float maxHealth,
        String skin,
        String attack,
        float attackDamage,
        float attackSeconds,
        String hand,
        String offhand,
        Map<String, List<String>> barks) {

    public boolean ranged() {
        return "ranged".equals(attack);
    }

    public List<String> barks(String kind) {
        return barks.getOrDefault(kind, List.of());
    }

    public static CompanionDefinition fromJson(String id, JsonObject json) {
        Map<String, List<String>> barks = new LinkedHashMap<>();
        if (json.has("barks") && json.get("barks").isJsonObject()) {
            for (var e : json.getAsJsonObject("barks").entrySet()) {
                List<String> lines = new ArrayList<>();
                if (e.getValue().isJsonArray()) for (JsonElement l : e.getValue().getAsJsonArray()) lines.add(l.getAsString());
                else lines.add(e.getValue().getAsString());
                barks.put(e.getKey(), List.copyOf(lines));
            }
        }
        return new CompanionDefinition(
                id,
                QuestDefinition.string(json, "name", id),
                QuestDefinition.string(json, "role", "Companion"),
                QuestDefinition.string(json, "summary", ""),
                QuestDefinition.string(json, "ability", "none"),
                json.has("amount") ? json.get("amount").getAsFloat() : 0f,
                json.has("interval_seconds") ? Math.max(1, json.get("interval_seconds").getAsInt()) : 5,
                json.has("radius") ? json.get("radius").getAsDouble() : 8.0,
                json.has("recall_seconds") ? json.get("recall_seconds").getAsInt() : 60,
                json.has("max_health") ? json.get("max_health").getAsFloat() : 20f,
                QuestDefinition.string(json, "skin", "minecraft:textures/entity/player/wide/steve.png"),
                QuestDefinition.string(json, "attack", "melee"),
                json.has("attack_damage") ? json.get("attack_damage").getAsFloat() : 3f,
                json.has("attack_seconds") ? Math.max(0.5f, json.get("attack_seconds").getAsFloat()) : 1.5f,
                QuestDefinition.string(json, "hand", ""),
                QuestDefinition.string(json, "offhand", ""),
                Collections.unmodifiableMap(barks));
    }
}
