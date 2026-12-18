package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * A boss dungeon loaded from data/<namespace>/kingdom_dungeons/<id>.json.
 * {@code theme} picks the arena look (see ArenaTheme). {@code bossCount} spawns that many of the boss
 * (the Knight Phantoms come as six); the fight is won when all of them are dead.
 * {@code gateDistance}, {@code gateBearing} (compass degrees, 0 = north) and {@code gateBiome}
 * (a biome tag such as "c:is_swamp", or empty) say where /kingdom admin gates build puts its overworld gate.
 * {@code halls} (optional) are the rooms of enemies the party fights through before the boss room (see HallRoom).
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
        int coinReward,
        String theme,
        int bossCount,
        int gateDistance,
        int gateBearing,
        String gateBiome,
        java.util.List<HallRoom> halls,
        int poolPicks) {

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
                json.has("coin_reward") ? Math.max(0, json.get("coin_reward").getAsInt()) : 0,
                QuestDefinition.string(json, "theme", "naga"),
                json.has("boss_count") ? json.get("boss_count").getAsInt() : 1,
                json.has("gate_distance") ? json.get("gate_distance").getAsInt() : 0,
                json.has("gate_bearing") ? json.get("gate_bearing").getAsInt() : 0,
                QuestDefinition.string(json, "gate_biome", ""),
                parseHalls(id, json),
                json.has("pool_picks") ? json.get("pool_picks").getAsInt() : Integer.MAX_VALUE);
        if (def.arenaRadius < 8 || def.arenaRadius > 60) throw new IllegalArgumentException("Dungeon " + id + ": arena_radius must be 8 to 60");
        if (def.maxPlayers < 1) throw new IllegalArgumentException("Dungeon " + id + ": max_players must be at least 1");
        if (def.bossCount < 1 || def.bossCount > 8) throw new IllegalArgumentException("Dungeon " + id + ": boss_count must be 1 to 8");
        if (def.gateDistance < 0 || def.gateDistance > 10_000) throw new IllegalArgumentException("Dungeon " + id + ": gate_distance must be 0 to 10000");
        if (def.halls.size() > 10) throw new IllegalArgumentException("Dungeon " + id + ": at most 10 rooms");
        if (def.hasHalls() && def.pickHalls(new java.util.Random(0)).size() > 6) throw new IllegalArgumentException("Dungeon " + id + ": a run may have at most 6 rooms");
        return def;
    }

    private static java.util.List<HallRoom> parseHalls(String id, JsonObject json) {
        if (!json.has("halls")) return java.util.List.of();
        java.util.List<HallRoom> out = new java.util.ArrayList<>();
        for (var e : json.getAsJsonArray("halls")) out.add(HallRoom.fromJson(id, e.getAsJsonObject()));
        return java.util.List.copyOf(out);
    }

    /**
     * The rooms one run fights through, in order: the fixed rooms before the pool, {@code poolPicks} rooms picked
     * from the pool in random order, then the fixed rooms after the pool (so every run is a little different).
     */
    public java.util.List<HallRoom> pickHalls(java.util.Random random) {
        java.util.List<HallRoom> before = new java.util.ArrayList<>();
        java.util.List<HallRoom> pool = new java.util.ArrayList<>();
        java.util.List<HallRoom> after = new java.util.ArrayList<>();
        for (HallRoom r : halls) {
            if (r.pool()) pool.add(r);
            else (pool.isEmpty() ? before : after).add(r);
        }
        java.util.Collections.shuffle(pool, random);
        java.util.List<HallRoom> out = new java.util.ArrayList<>(before);
        out.addAll(pool.subList(0, Math.min(pool.size(), Math.max(0, poolPicks))));
        out.addAll(after);
        return out;
    }

    /** True when the party fights through halls before reaching the boss (a dungeon raid). */
    public boolean hasHalls() {
        return !halls.isEmpty();
    }
}
