package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One room of a boss dungeon raid (the rooms you fight through before the boss), from the "halls" list in
 * data/<namespace>/kingdom_dungeons/<id>.json. Draft numbers.
 * <ul>
 * <li>{@code kind}: the room's shape (see {@link HallLayout.Kind}): hall, great_hall, pit, ambush, flooded, guardian.</li>
 * <li>{@code waves}: each wave's enemies (id to count, for one player) and elites (id to count). The next wave comes
 *     when the one before is nearly down. A plain {@code enemies} map is one wave.</li>
 * <li>{@code perExtraPlayer}: extra ordinary enemies in each wave for each player after the first.</li>
 * <li>{@code guardian}: an optional named, much tougher enemy that leads the room (comes with the first wave).</li>
 * <li>{@code guardianHealth}: its health multiplier for one player; each extra player adds a half.</li>
 * <li>{@code coinReward}: coins each fighter gets when the room is cleared.</li>
 * <li>{@code supplies}: a chest of food, arrows and a healing potion per fighter appears when it's cleared.</li>
 * <li>{@code pool}: one of the rooms a run picks from at random (see {@link DungeonDefinition#pickHalls}).</li>
 * </ul>
 */
public record HallRoom(String name, HallLayout.Kind kind, List<Wave> waves, int perExtraPlayer, String guardian, String guardianName,
        double guardianHealth, int coinReward, boolean supplies, boolean pool) {

    /** Most enemies one wave spawns, whatever the party size (keeps big parties from turning it into lag). */
    public static final int MAX_PER_WAVE = 16;

    /** One wave: ordinary enemies and elites (tougher, glowing, with one random trick), for one player. */
    public record Wave(Map<String, Integer> enemies, Map<String, Integer> elites) {
        public int size() {
            int n = 0;
            for (int v : enemies.values()) n += v;
            for (int v : elites.values()) n += v;
            return n;
        }
    }

    public static HallRoom fromJson(String dungeonId, JsonObject json) {
        String name = QuestDefinition.string(json, "name", "Hall");
        String where = "Dungeon " + dungeonId + " room " + name;
        List<Wave> waves = new ArrayList<>();
        if (json.has("waves")) {
            for (JsonElement w : json.getAsJsonArray("waves")) {
                JsonObject o = w.getAsJsonObject();
                waves.add(new Wave(counts(where, o, "enemies"), counts(where, o, "elites")));
            }
        } else if (json.has("enemies") || json.has("elites")) {
            waves.add(new Wave(counts(where, json, "enemies"), counts(where, json, "elites")));
        }
        waves.removeIf(w -> w.size() == 0);
        String guardian = QuestDefinition.string(json, "guardian", "");
        if (waves.isEmpty() && guardian.isEmpty()) throw new IllegalArgumentException(where + " has no enemies");
        if (waves.size() > 4) throw new IllegalArgumentException(where + ": at most 4 waves");
        HallLayout.Kind kind;
        try {
            kind = HallLayout.Kind.valueOf(QuestDefinition.string(json, "kind", guardian.isEmpty() ? "hall" : "guardian").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(where + ": unknown kind " + json.get("kind"));
        }
        if (kind == HallLayout.Kind.ENTRY) throw new IllegalArgumentException(where + ": entry isn't a room kind");
        HallRoom room = new HallRoom(name, kind, List.copyOf(waves),
                json.has("per_extra_player") ? json.get("per_extra_player").getAsInt() : 2,
                guardian,
                QuestDefinition.string(json, "guardian_name", ""),
                json.has("guardian_health") ? json.get("guardian_health").getAsDouble() : 3.0,
                json.has("coin_reward") ? Math.max(0, json.get("coin_reward").getAsInt()) : 0,
                json.has("supplies") && json.get("supplies").getAsBoolean(),
                json.has("pool") && json.get("pool").getAsBoolean());
        if (room.perExtraPlayer < 0 || room.perExtraPlayer > 6) throw new IllegalArgumentException(where + ": per_extra_player must be 0 to 6");
        if (room.guardianHealth < 1 || room.guardianHealth > 12) throw new IllegalArgumentException(where + ": guardian_health must be 1 to 12");
        return room;
    }

    private static Map<String, Integer> counts(String where, JsonObject json, String key) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (!json.has(key)) return Collections.unmodifiableMap(out);
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject(key).entrySet()) {
            int n = e.getValue().getAsInt();
            if (n < 0 || n > MAX_PER_WAVE) throw new IllegalArgumentException(where + ": bad count for " + e.getKey());
            if (n > 0) out.put(e.getKey(), n);
        }
        return Collections.unmodifiableMap(out);
    }

    public int waveCount() {
        return Math.max(1, waves.size());
    }

    /**
     * The ordinary enemies of wave {@code wave} for a party of {@code players} (elites and the guardian not included):
     * the base counts, plus {@code perExtraPlayer} more for each player after the first, taken from the list in turn.
     * A wave never has more than {@link #MAX_PER_WAVE} enemies in all.
     */
    public List<String> spawnList(int wave, int players) {
        if (wave < 0 || wave >= waves.size()) return List.of();
        Wave w = waves.get(wave);
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : w.enemies().entrySet()) {
            for (int i = 0; i < e.getValue(); i++) out.add(e.getKey());
        }
        List<String> kinds = new ArrayList<>(w.enemies().keySet());
        int extra = kinds.isEmpty() ? 0 : perExtraPlayer * Math.max(0, players - 1);
        for (int i = 0; i < extra; i++) out.add(kinds.get(i % kinds.size()));
        int cap = MAX_PER_WAVE - eliteList(wave).size() - (wave == 0 && hasGuardian() ? 1 : 0);
        return out.size() > cap ? new ArrayList<>(out.subList(0, Math.max(0, cap))) : out;
    }

    /** The elites of wave {@code wave} (they don't grow with the party; they're already the hard part). */
    public List<String> eliteList(int wave) {
        if (wave < 0 || wave >= waves.size()) return List.of();
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : waves.get(wave).elites().entrySet()) {
            for (int i = 0; i < e.getValue(); i++) out.add(e.getKey());
        }
        return out;
    }

    /** The guardian's health multiplier for a party of {@code players}. */
    public double guardianHealthFor(int players) {
        return guardianHealth + 0.5 * Math.max(0, players - 1);
    }

    public boolean hasGuardian() {
        return !guardian.isEmpty();
    }
}
