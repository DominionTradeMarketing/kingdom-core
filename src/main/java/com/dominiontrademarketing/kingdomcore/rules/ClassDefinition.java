package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A class and its skill tree, loaded from data/kingdom_core/kingdom_classes/<id>.json.
 */
/** {@code icon} is an item id shown in menus, like "minecraft:bow". */
/** {@code starterKit} maps item ids to counts, handed out the first time a player takes the class. */
public record ClassDefinition(String id, String name, String role, String icon, int order, List<Skill> skills,
                              java.util.Map<String, Integer> starterKit) {

    /**
     * One skill. Actives go in a key slot and have a cooldown; passives are always on once bought.
     * Cooldown is in seconds and only matters for actives.
     */
    public record Skill(String id, String name, int tier, boolean active, int cooldownSeconds, String description, String icon) {
        /** Registry key used by the code that runs the skill, such as "warrior:charge". */
        public String key(String classId) {
            return classId + ":" + id;
        }
    }

    public static final int MAX_TIER = 4;


    public Skill skill(String skillId) {
        for (Skill s : skills) if (s.id().equals(skillId)) return s;
        return null;
    }

    public static ClassDefinition fromJson(String id, JsonObject json) {
        List<Skill> skills = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("skills")) {
            JsonObject o = e.getAsJsonObject();
            String type = QuestDefinition.string(o, "type", "active").toLowerCase(Locale.ROOT);
            int tier = o.get("tier").getAsInt();
            if (tier < 1 || tier > MAX_TIER) throw new IllegalArgumentException("Class " + id + ": tier must be 1 to " + MAX_TIER);
            boolean active = type.equals("active");
            if (!active && !type.equals("passive")) throw new IllegalArgumentException("Class " + id + ": type must be active or passive");
            skills.add(new Skill(o.get("id").getAsString(), QuestDefinition.string(o, "name", o.get("id").getAsString()), tier, active,
                    o.has("cooldown") ? o.get("cooldown").getAsInt() : 0, QuestDefinition.string(o, "description", ""),
                    QuestDefinition.string(o, "icon", "minecraft:book")));
        }
        return new ClassDefinition(id, QuestDefinition.string(json, "name", id), QuestDefinition.string(json, "role", ""),
                QuestDefinition.string(json, "icon", "minecraft:book"),
                json.has("order") ? json.get("order").getAsInt() : 99, List.copyOf(skills), starterKit(json));
    }

    private static java.util.Map<String, Integer> starterKit(JsonObject json) {
        java.util.Map<String, Integer> kit = new java.util.LinkedHashMap<>();
        if (json.has("starter_kit")) {
            for (var e : json.getAsJsonObject("starter_kit").entrySet()) kit.put(e.getKey(), Math.max(1, e.getValue().getAsInt()));
        }
        return java.util.Collections.unmodifiableMap(kit);
    }
}
