package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Optional world events, from data/kingdom_core/kingdom_settings/world_events.json. All Draft numbers.
 * Players opt in themselves; nothing here happens to anyone who hasn't. Plain Java so it can be unit tested.
 *
 * @param intervalMinutes  about this long between events (while someone opted in is out in the wilds)
 * @param jitterMinutes    plus or minus this much, so they don't feel like a clock
 * @param firstAfterMinutes the first one after a restart comes this soon
 * @param durationMinutes  an event that isn't finished by then fades away
 * @param joinRadius       opted-in players this close take part (and are paid)
 * @param announceRadius   opted-in players this close are told and get the HUD arrow
 * @param minDistance      how far from the chosen player the event starts, nearest
 * @param maxDistance      ... and furthest
 * @param coins            coins for everyone who took part
 * @param coinsPerTier     extra coins per enemy tier where it happened
 * @param weaponChance     chance each participant also gets a rolled weapon
 * @param events           the kinds of event
 */
public record WorldEventSettings(int intervalMinutes, int jitterMinutes, int firstAfterMinutes, int durationMinutes,
        int joinRadius, int announceRadius, int minDistance, int maxDistance, int coins, int coinsPerTier,
        double weaponChance, List<Kind> events) {

    /** One enemy an event can use, from {@code minTier} out. {@code name} is only for elites. */
    public record Mob(String id, int minTier, String name) {}

    /**
     * One kind of event.
     *
     * @param waves     ordinary waves before the elite
     * @param waveSize  enemies per wave with one player
     * @param perPlayer extra enemies per wave for each more player taking part
     * @param eliteHealth the elite's health multiplier
     */
    public record Kind(String id, String name, String text, int minTier, boolean nightOnly, int waves, int waveSize,
            int perPlayer, double eliteHealth, List<Mob> mobs, List<Mob> elites) {

        /** Enemies that may come at this tier. */
        public List<Mob> mobsAt(int tier) {
            return mobs.stream().filter(m -> m.minTier() <= tier).toList();
        }

        /** The strongest elite allowed at this tier (the last listed that fits), or null. */
        @Nullable
        public Mob eliteAt(int tier) {
            Mob best = null;
            for (Mob m : elites) if (m.minTier() <= tier) best = m;
            return best;
        }

        /** Enemies in one ordinary wave for this many players. */
        public int waveSize(int players) {
            return waveSize + perPlayer * Math.max(0, players - 1);
        }

        public boolean allowed(int tier, boolean night) {
            return tier >= minTier && (!nightOnly || night) && !mobsAt(tier).isEmpty() && eliteAt(tier) != null;
        }
    }

    public static final WorldEventSettings DEFAULTS = new WorldEventSettings(40, 10, 10, 8, 48, 600, 40, 70, 40, 15, 0.25,
            List.of(new Kind("bandit_ambush", "Bandit Ambush", "Bandits are raiding the road", 1, false, 2, 3, 2, 2.5,
                    List.of(new Mob("kingdom_core:road_bandit", 1, "")),
                    List.of(new Mob("kingdom_core:road_bandit", 1, "Bandit Captain")))));

    public static WorldEventSettings fromJson(String id, JsonObject json) {
        List<Kind> kinds = new ArrayList<>();
        if (json.has("events")) {
            for (JsonElement e : json.getAsJsonArray("events")) {
                JsonObject k = e.getAsJsonObject();
                kinds.add(new Kind(k.get("id").getAsString(), k.get("name").getAsString(),
                        k.has("text") ? k.get("text").getAsString() : "",
                        k.has("min_tier") ? Math.max(1, k.get("min_tier").getAsInt()) : 1,
                        k.has("night_only") && k.get("night_only").getAsBoolean(),
                        k.has("waves") ? Math.max(0, k.get("waves").getAsInt()) : 2,
                        k.has("wave_size") ? Math.max(1, k.get("wave_size").getAsInt()) : 3,
                        k.has("per_player") ? Math.max(0, k.get("per_player").getAsInt()) : 2,
                        k.has("elite_health") ? Math.max(1, k.get("elite_health").getAsDouble()) : 2.5,
                        mobs(k.getAsJsonArray("mobs")), mobs(k.getAsJsonArray("elites"))));
            }
        }
        return new WorldEventSettings(
                json.has("interval_minutes") ? Math.max(5, json.get("interval_minutes").getAsInt()) : DEFAULTS.intervalMinutes,
                json.has("jitter_minutes") ? Math.max(0, json.get("jitter_minutes").getAsInt()) : DEFAULTS.jitterMinutes,
                json.has("first_after_minutes") ? Math.max(1, json.get("first_after_minutes").getAsInt()) : DEFAULTS.firstAfterMinutes,
                json.has("duration_minutes") ? Math.max(2, json.get("duration_minutes").getAsInt()) : DEFAULTS.durationMinutes,
                json.has("join_radius") ? Math.max(16, json.get("join_radius").getAsInt()) : DEFAULTS.joinRadius,
                json.has("announce_radius") ? Math.max(64, json.get("announce_radius").getAsInt()) : DEFAULTS.announceRadius,
                json.has("min_distance") ? Math.max(16, json.get("min_distance").getAsInt()) : DEFAULTS.minDistance,
                json.has("max_distance") ? Math.max(24, json.get("max_distance").getAsInt()) : DEFAULTS.maxDistance,
                json.has("coins") ? Math.max(0, json.get("coins").getAsInt()) : DEFAULTS.coins,
                json.has("coins_per_tier") ? Math.max(0, json.get("coins_per_tier").getAsInt()) : DEFAULTS.coinsPerTier,
                json.has("weapon_chance") ? Math.max(0, Math.min(1, json.get("weapon_chance").getAsDouble())) : DEFAULTS.weaponChance,
                kinds.isEmpty() ? DEFAULTS.events : List.copyOf(kinds));
    }

    private static List<Mob> mobs(@Nullable JsonArray array) {
        List<Mob> out = new ArrayList<>();
        if (array == null) return out;
        for (JsonElement e : array) {
            JsonObject m = e.getAsJsonObject();
            out.add(new Mob(m.get("id").getAsString(), m.has("min_tier") ? m.get("min_tier").getAsInt() : 1,
                    m.has("name") ? m.get("name").getAsString() : ""));
        }
        return List.copyOf(out);
    }

    /** Coins for taking part in an event at this tier. */
    public int reward(int tier) {
        return coins + coinsPerTier * Math.max(0, tier - 1);
    }

    /** Milliseconds until the next event, from now. */
    public long nextDelayMs(Random random) {
        int jitter = jitterMinutes == 0 ? 0 : random.nextInt(2 * jitterMinutes + 1) - jitterMinutes;
        return Math.max(5, intervalMinutes + jitter) * 60_000L;
    }

    /** A random kind that fits this tier and time of day, or null. */
    @Nullable
    public Kind pick(Random random, int tier, boolean night) {
        List<Kind> ok = events.stream().filter(k -> k.allowed(tier, night)).toList();
        return ok.isEmpty() ? null : ok.get(random.nextInt(ok.size()));
    }

    @Nullable
    public Kind kind(String id) {
        return events.stream().filter(k -> k.id().equals(id)).findFirst().orElse(null);
    }
}
