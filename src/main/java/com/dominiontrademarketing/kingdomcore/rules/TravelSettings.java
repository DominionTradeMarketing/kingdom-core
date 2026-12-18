package com.dominiontrademarketing.kingdomcore.rules;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

import com.google.gson.JsonObject;

/**
 * Fast travel rules, from data/kingdom_core/kingdom_settings/travel.json. All Draft numbers.
 *
 * @param baseCost          coins for any trip (except to town when {@code townFree})
 * @param costPer500        extra coins per 500 blocks travelled
 * @param townFree          trips to town cost nothing
 * @param cooldownSeconds   wait between trips
 * @param warmupSeconds     stand still this long before you go (moving or getting hit cancels)
 * @param discoverRadius    walk this close to a boss gate to unlock it as a travel point
 * @param mapClickRadius    "Teleport here" on Xaero's map goes to the nearest unlocked point within this many blocks
 * @param minDistance       closer than this, the trip is refused ("you're already here")
 * @param tpaWarmupSeconds  teleport requests (/tpa, /tpahere): the player who moves stands still this long after the accept
 * @param tpaCooldownSeconds teleport requests: wait between two player teleports (separate from the fast travel cooldown)
 * @param tpaExpireSeconds  teleport requests: an unanswered request is dropped after this long
 */
public record TravelSettings(int baseCost, int costPer500, boolean townFree, int cooldownSeconds, int warmupSeconds,
                             int discoverRadius, int mapClickRadius, int minDistance,
                             int tpaWarmupSeconds, int tpaCooldownSeconds, int tpaExpireSeconds) {
    public static final TravelSettings DEFAULTS = new TravelSettings(5, 2, true, 60, 3, 48, 160, 48, 3, 30, 60);

    public static TravelSettings fromJson(String id, JsonObject json) {
        return new TravelSettings(
                json.has("base_cost") ? Math.max(0, json.get("base_cost").getAsInt()) : DEFAULTS.baseCost,
                json.has("cost_per_500_blocks") ? Math.max(0, json.get("cost_per_500_blocks").getAsInt()) : DEFAULTS.costPer500,
                json.has("town_free") ? json.get("town_free").getAsBoolean() : DEFAULTS.townFree,
                json.has("cooldown_seconds") ? Math.max(0, json.get("cooldown_seconds").getAsInt()) : DEFAULTS.cooldownSeconds,
                json.has("warmup_seconds") ? Math.max(0, json.get("warmup_seconds").getAsInt()) : DEFAULTS.warmupSeconds,
                json.has("discover_radius") ? Math.max(4, json.get("discover_radius").getAsInt()) : DEFAULTS.discoverRadius,
                json.has("map_click_radius") ? Math.max(0, json.get("map_click_radius").getAsInt()) : DEFAULTS.mapClickRadius,
                json.has("min_distance") ? Math.max(0, json.get("min_distance").getAsInt()) : DEFAULTS.minDistance,
                json.has("tpa_warmup_seconds") ? Math.max(0, json.get("tpa_warmup_seconds").getAsInt()) : DEFAULTS.tpaWarmupSeconds,
                json.has("tpa_cooldown_seconds") ? Math.max(0, json.get("tpa_cooldown_seconds").getAsInt()) : DEFAULTS.tpaCooldownSeconds,
                json.has("tpa_expire_seconds") ? Math.max(10, json.get("tpa_expire_seconds").getAsInt()) : DEFAULTS.tpaExpireSeconds);
    }

    /** Coins for a trip of {@code distance} blocks. {@code toTown} trips are free when {@code townFree}. */
    public int cost(double distance, boolean toTown) {
        if (toTown && townFree) return 0;
        return baseCost + costPer500 * (int) Math.floor(Math.max(0, distance) / 500.0);
    }

    /** A map click's target: where on the map (x, z) the player asked to go. */
    public record MapClick(double x, double z) {}

    // /tp [target] x y z, as Xaero's maps send it ("/tp @s {x} {y} {z}" by default). y may be "~" when unknown.
    private static final String NUM = "(~?-?\\d+(?:\\.\\d+)?|~)";
    private static final Pattern TELEPORT = Pattern.compile(
            "^/?(?:minecraft:)?(?:tp|teleport)\\s+(?:(?!~|-?\\d)\\S+\\s+)?" + NUM + "\\s+" + NUM + "\\s+" + NUM + "\\s*$");

    /**
     * Reads a teleport command like Xaero's map sends. Relative x or z ("~5") count from {@code fromX}/{@code fromZ}.
     * Null if it isn't a plain "teleport me to x y z" command (other targets, "facing", rotations...).
     */
    @Nullable
    public static MapClick parseTeleport(String command, double fromX, double fromZ) {
        Matcher m = TELEPORT.matcher(command.trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) return null;
        Double x = coord(m.group(1), fromX);
        Double z = coord(m.group(3), fromZ);
        return x == null || z == null ? null : new MapClick(x, z);
    }

    // "/tp Name" (a player name, nothing else): non-operators get a teleport request to that player instead.
    private static final Pattern TELEPORT_TO_PLAYER = Pattern.compile("^/?(?:minecraft:)?(?:tp|teleport)\\s+([A-Za-z0-9_]{3,16})\\s*$");

    /** The player name in a plain "/tp Name" command, or null for anything else (coordinates, selectors, two names...). */
    @Nullable
    public static String parsePlayerTeleport(String command) {
        Matcher m = TELEPORT_TO_PLAYER.matcher(command.trim());
        if (!m.matches() || m.group(1).chars().allMatch(Character::isDigit)) return null;
        return m.group(1);
    }

    @Nullable
    private static Double coord(String s, double from) {
        try {
            if (s.equals("~")) return from;
            if (s.startsWith("~")) return from + Double.parseDouble(s.substring(1));
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
