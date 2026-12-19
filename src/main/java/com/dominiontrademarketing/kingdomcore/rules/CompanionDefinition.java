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
 * <p>Animal companions ({@code "kind": "animal"}) share the same slot and abilities but are drawn with a GeckoLib model
 * ({@code model}: geo/entity/&lt;model&gt;.geo.json and its animations) in their own coat ({@code texture}), and have no
 * held items. Two animal abilities: "pounce" leaps at the monster it fights for amount damage and slows it; "howl" gives
 * everyone near Speed and Strength; "fairy" (Fairy) mends whoever is hurt worst a little and lifts the monster it
 * fights into the air for a moment; "breath" (Ember Whelp) breathes fire in a cone in front of it; "mark" (Moss Owl)
 * marks the monsters in the fight so they take more damage from you and your party. {@code icon} is the item shown for
 * it in menus and the party frame. {@code flies}: it hovers by its owner's shoulder instead of walking;
 * {@code scale}: how big its model is drawn (0.5 = half size).
 *
 * <p>{@code looks}: other looks the owner can pick on the Companions tab, look id to {@code {"name", "texture"}} (a
 * 64x64 player skin for a person, the model's texture for an animal). The look from {@code skin} / {@code texture} is
 * always first, id "classic", named by {@code look_name}. Looks are free and only change how it is drawn.
 *
 * <p>{@code tuning}: optional balance numbers per companion (see {@link #tune}), like the Cleric's "heal_below".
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
        Map<String, List<String>> barks,
        String kind,
        String model,
        String texture,
        String icon,
        boolean flies,
        float scale,
        Map<String, Double> tuning,
        Map<String, Look> looks) {

    /** Longest name a player can give a companion. Fits the name tag, the party frame and a menu row. */
    public static final int NAME_MAX = 16;

    /**
     * A typed name made safe to show: letters, digits, spaces, ' and - only (so no colour codes or odd symbols on a
     * name tag), single spaces, at most {@link #NAME_MAX} long. Empty when nothing usable is left.
     */
    public static String cleanName(String typed) {
        StringBuilder out = new StringBuilder();
        for (char ch : typed.trim().toCharArray()) {
            boolean ok = Character.isLetterOrDigit(ch) || ch == '\'' || ch == '-';
            if (ch == ' ' && out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
            else if (ok) out.append(ch);
        }
        String name = out.toString().trim();
        if (name.length() > NAME_MAX) name = name.substring(0, NAME_MAX).trim();
        boolean letter = false;
        for (char ch : name.toCharArray()) letter |= Character.isLetter(ch);
        return letter ? name : "";
    }

    /** One way a companion can look: its id, the name players read, and its texture ("" = the model's own). */
    public record Look(String id, String name, String texture) {}

    /** The id of the look every companion starts with. */
    public static final String CLASSIC = "classic";

    /** The look {@code lookId}, or the starting look when it is empty or no longer exists. */
    public Look look(String lookId) {
        Look l = lookId == null ? null : looks.get(lookId);
        return l != null ? l : looks.get(CLASSIC);
    }


    public boolean ranged() {
        return "ranged".equals(attack);
    }

    /**
     * A balance number from the data file's "tuning" block (like "heal_below": 0.7 or "buff_seconds": 6), else
     * {@code fallback}. Keeps every companion's numbers in its JSON so they can be tuned without code.
     */
    public double tune(String key, double fallback) {
        return tuning.getOrDefault(key, fallback);
    }

    /** A wolf, boar and so on, drawn with its own model rather than as a person. */
    public boolean animal() {
        return "animal".equals(kind);
    }

    /** The item shown for this companion in menus and on the party frame. */
    public String iconItem() {
        if (!icon.isEmpty()) return icon;
        return hand.isEmpty() ? "minecraft:totem_of_undying" : hand;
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
                Collections.unmodifiableMap(barks),
                QuestDefinition.string(json, "kind", "person"),
                QuestDefinition.string(json, "model", ""),
                QuestDefinition.string(json, "texture", ""),
                QuestDefinition.string(json, "icon", ""),
                json.has("flies") && json.get("flies").getAsBoolean(),
                json.has("scale") ? json.get("scale").getAsFloat() : 1f,
                tuning(json),
                looks(json));
    }

    private static Map<String, Look> looks(JsonObject json) {
        Map<String, Look> out = new LinkedHashMap<>();
        boolean animal = "animal".equals(QuestDefinition.string(json, "kind", "person"));
        String first = animal ? QuestDefinition.string(json, "texture", "")
                : QuestDefinition.string(json, "skin", "minecraft:textures/entity/player/wide/steve.png");
        out.put(CLASSIC, new Look(CLASSIC, QuestDefinition.string(json, "look_name", "Classic"), first));
        if (json.has("looks") && json.get("looks").isJsonObject()) {
            for (var e : json.getAsJsonObject("looks").entrySet()) {
                if (!e.getValue().isJsonObject() || CLASSIC.equals(e.getKey())) continue;
                JsonObject o = e.getValue().getAsJsonObject();
                out.put(e.getKey(), new Look(e.getKey(), QuestDefinition.string(o, "name", e.getKey()), QuestDefinition.string(o, "texture", first)));
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Double> tuning(JsonObject json) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (json.has("tuning") && json.get("tuning").isJsonObject()) {
            for (var e : json.getAsJsonObject("tuning").entrySet()) {
                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) out.put(e.getKey(), e.getValue().getAsDouble());
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
