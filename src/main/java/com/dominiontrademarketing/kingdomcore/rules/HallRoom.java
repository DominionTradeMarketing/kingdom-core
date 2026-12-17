package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One hall of a boss dungeon raid (the rooms you fight through before the boss), from the "halls" list in
 * data/<namespace>/kingdom_dungeons/<id>.json. Draft numbers.
 * <ul>
 * <li>{@code enemies}: entity id to how many, for one player.</li>
 * <li>{@code perExtraPlayer}: extra enemies for each player after the first (taken from the list in turn).</li>
 * <li>{@code guardian}: an optional named, tougher enemy that leads the hall (empty for none).</li>
 * <li>{@code guardianHealth}: its health multiplier for one player; each extra player adds a quarter.</li>
 * <li>{@code coinReward}: coins each fighter gets when the hall is cleared.</li>
 * <li>{@code supplies}: a chest of food, arrows and a healing potion per fighter appears when it's cleared.</li>
 * </ul>
 */
public record HallRoom(String name, Map<String, Integer> enemies, int perExtraPlayer, String guardian, String guardianName,
        double guardianHealth, int coinReward, boolean supplies) {

    /** Most enemies one hall spawns, whatever the party size (keeps big parties from turning it into lag). */
    public static final int MAX_ENEMIES = 14;

    public static HallRoom fromJson(String dungeonId, JsonObject json) {
        String name = QuestDefinition.string(json, "name", "Hall");
        Map<String, Integer> enemies = new LinkedHashMap<>();
        if (json.has("enemies")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("enemies").entrySet()) {
                int n = e.getValue().getAsInt();
                if (n < 0 || n > MAX_ENEMIES) throw new IllegalArgumentException("Dungeon " + dungeonId + " hall " + name + ": bad count for " + e.getKey());
                if (n > 0) enemies.put(e.getKey(), n);
            }
        }
        String guardian = QuestDefinition.string(json, "guardian", "");
        if (enemies.isEmpty() && guardian.isEmpty()) {
            throw new IllegalArgumentException("Dungeon " + dungeonId + " hall " + name + " has no enemies");
        }
        HallRoom room = new HallRoom(name, Collections.unmodifiableMap(enemies),
                json.has("per_extra_player") ? json.get("per_extra_player").getAsInt() : 1,
                guardian,
                QuestDefinition.string(json, "guardian_name", ""),
                json.has("guardian_health") ? json.get("guardian_health").getAsDouble() : 2.0,
                json.has("coin_reward") ? Math.max(0, json.get("coin_reward").getAsInt()) : 0,
                json.has("supplies") && json.get("supplies").getAsBoolean());
        if (room.perExtraPlayer < 0 || room.perExtraPlayer > 4) throw new IllegalArgumentException("Dungeon " + dungeonId + " hall " + name + ": per_extra_player must be 0 to 4");
        if (room.guardianHealth < 1 || room.guardianHealth > 10) throw new IllegalArgumentException("Dungeon " + dungeonId + " hall " + name + ": guardian_health must be 1 to 10");
        return room;
    }

    /**
     * The ordinary enemies to spawn for a party of {@code players} (the guardian not included): the base counts,
     * plus {@code perExtraPlayer} more for each player after the first, taken from the list in turn, at most
     * {@link #MAX_ENEMIES} in all.
     */
    public List<String> spawnList(int players) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : enemies.entrySet()) {
            for (int i = 0; i < e.getValue(); i++) out.add(e.getKey());
        }
        List<String> kinds = new ArrayList<>(enemies.keySet());
        int extra = kinds.isEmpty() ? 0 : perExtraPlayer * Math.max(0, players - 1);
        for (int i = 0; i < extra; i++) out.add(kinds.get(i % kinds.size()));
        int cap = MAX_ENEMIES - (guardian.isEmpty() ? 0 : 1);
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** The guardian's health multiplier for a party of {@code players}. */
    public double guardianHealthFor(int players) {
        return guardianHealth + 0.25 * Math.max(0, players - 1);
    }

    public boolean hasGuardian() {
        return !guardian.isEmpty();
    }
}
