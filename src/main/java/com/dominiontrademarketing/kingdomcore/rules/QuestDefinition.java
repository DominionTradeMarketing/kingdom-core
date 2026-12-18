package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A quest loaded from data/<namespace>/kingdom_quests/<id>.json.
 */
public record QuestDefinition(
        String id,
        String name,
        String giver,
        String description,
        String requiresBoss,
        String requiresQuest,
        List<Objective> objectives,
        String rewardCompanion,
        int rewardCoins,
        boolean repeatable,
        int cooldownMinutes) {

    /** Where a player stands with a quest. */
    public enum Status { ACTIVE, AVAILABLE, LOCKED, COOLDOWN, DONE }

    /**
     * @param readyAt game tick when a repeatable quest can be taken again (0 if never done)
     */
    public Status status(boolean active, java.util.Set<String> completed, java.util.Set<String> bossClears, long readyAt, long now) {
        if (active) return Status.ACTIVE;
        if (!requiresBoss.isEmpty() && !bossClears.contains(requiresBoss)) return Status.LOCKED;
        if (!requiresQuest.isEmpty() && !completed.contains(requiresQuest)) return Status.LOCKED;
        if (repeatable) return now < readyAt ? Status.COOLDOWN : Status.AVAILABLE;
        return completed.contains(id) ? Status.DONE : Status.AVAILABLE;
    }

    public enum ObjectiveType { KILL, DELIVER, BOSS, VISIT }

    /**
     * KILL: defeat {@code count} of entity {@code target}. DELIVER: hand in {@code count} of item {@code target}.
     * BOSS: clear the boss dungeon {@code target} (like "naga"), alone or with friends; count is always 1.
     * VISIT: talk to the town NPC whose role id is {@code target} (like "banker"); count is always 1. Used by the
     * "Discover" quests that introduce a system, like FFXIV's feature quests.
     * {@code hint} (optional) tells a new player how and where, for the HUD tracker: "Spiders come out at night".
     * {@code from} (optional, DELIVER only) is the creature the item comes from, like minecraft:spider for spider eyes:
     * the HUD points at the nearest one, the hunt helper brings some near, and each one killed drops the item while
     * the player still needs it.
     */
    public record Objective(ObjectiveType type, String target, int count, String text, String hint, String from) {
        public Objective(ObjectiveType type, String target, int count, String text, String hint) {
            this(type, target, count, text, hint, "");
        }

        /** The creature to hunt for this objective (entity id), or "" if it isn't a hunt. */
        public String hunt() {
            return switch (type) {
                case KILL -> target;
                case DELIVER -> from;
                case BOSS, VISIT -> "";
            };
        }
    }

    public static QuestDefinition fromJson(String id, JsonObject json) {
        List<Objective> objectives = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("objectives");
        if (array != null) {
            for (JsonElement element : array) {
                JsonObject o = element.getAsJsonObject();
                ObjectiveType type = ObjectiveType.valueOf(o.get("type").getAsString().toUpperCase(java.util.Locale.ROOT));
                int count = type == ObjectiveType.BOSS || type == ObjectiveType.VISIT ? 1 : o.has("count") ? o.get("count").getAsInt() : 1;
                if (count < 1) throw new IllegalArgumentException("Quest " + id + ": count must be at least 1");
                objectives.add(new Objective(type, o.get("target").getAsString(), count, string(o, "text", ""), string(o, "hint", ""),
                        type == ObjectiveType.DELIVER ? string(o, "from", "") : ""));
            }
        }
        JsonObject rewards = json.has("rewards") ? json.getAsJsonObject("rewards") : new JsonObject();
        return new QuestDefinition(
                id,
                string(json, "name", id),
                string(json, "giver", ""),
                string(json, "description", ""),
                string(json, "requires_boss", ""),
                string(json, "requires_quest", ""),
                List.copyOf(objectives),
                string(rewards, "companion", ""),
                rewards.has("coins") ? Math.max(0, rewards.get("coins").getAsInt()) : 0,
                json.has("repeatable") && json.get("repeatable").getAsBoolean(),
                json.has("cooldown_minutes") ? Math.max(0, json.get("cooldown_minutes").getAsInt()) : 0);
    }

    static String string(JsonObject json, String key, String fallback) {
        return json.has(key) ? json.get(key).getAsString() : fallback;
    }
}
