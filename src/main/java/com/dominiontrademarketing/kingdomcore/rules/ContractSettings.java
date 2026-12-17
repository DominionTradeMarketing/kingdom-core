package com.dominiontrademarketing.kingdomcore.rules;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Daily contracts, from data/kingdom_core/kingdom_settings/contracts.json (Draft numbers). Every day the server picks
 * {@code perDay} contracts from the list, the same ones for everyone so friends can do them together. They reset at
 * midnight in {@code zone}. Missing a day costs nothing. Plain Java so the daily pick can be unit tested.
 *
 * @param zone        the time zone whose midnight starts a new day
 * @param perDay      contracts a day
 * @param chestCoins  coins in the Daily Chest for finishing all of them
 * @param partyRange  party members within this many blocks share kills
 * @param contracts   the list to pick from
 */
public record ContractSettings(String zone, int perDay, int chestCoins, int partyRange, List<Template> contracts) {

    public enum Type { KILL, KILL_FAR, MINE, HARVEST, BOUNTY }

    /**
     * One kind of contract. {@code text} has "{n}" where the count goes. {@code target}: an entity id or "#tag" or
     * "monster" for KILL, a block id or "#tag" for MINE, the lowest enemy ring tier for KILL_FAR, unused otherwise.
     */
    public record Template(String id, String text, Type type, String target, int min, int max, int coins) {
        public String text(int n) {
            return text.replace("{n}", Integer.toString(n));
        }
    }

    /** A contract for one day: the template and how many. */
    public record Daily(Template template, int count) {
        public String text() {
            return template.text(count);
        }
    }

    public static final ContractSettings DEFAULTS = new ContractSettings("America/New_York", 3, 60, 64, List.of(
            new Template("slay_monsters", "Slay {n} monsters", Type.KILL, "monster", 15, 25, 25),
            new Template("ores", "Mine {n} ores", Type.MINE, "#c:ores", 16, 24, 25),
            new Template("bounty", "Finish a bounty from the Bounty Master", Type.BOUNTY, "", 1, 1, 30)));

    public static ContractSettings fromJson(String id, JsonObject json) {
        List<Template> list = new ArrayList<>();
        JsonArray arr = json.has("contracts") ? json.getAsJsonArray("contracts") : new JsonArray();
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            String cid = o.get("id").getAsString();
            Type type = Type.valueOf(o.get("type").getAsString().toUpperCase(Locale.ROOT));
            int min = 1, max = 1;
            if (o.has("count")) {
                JsonArray c = o.getAsJsonArray("count");
                min = Math.max(1, c.get(0).getAsInt());
                max = Math.max(min, c.size() > 1 ? c.get(1).getAsInt() : min);
            }
            list.add(new Template(cid, o.get("text").getAsString(), type, o.has("target") ? o.get("target").getAsString() : "",
                    min, max, o.has("coins") ? Math.max(0, o.get("coins").getAsInt()) : 0));
        }
        if (list.isEmpty()) list.addAll(DEFAULTS.contracts);
        String zone = json.has("time_zone") ? json.get("time_zone").getAsString() : DEFAULTS.zone;
        try {
            ZoneId.of(zone);
        } catch (RuntimeException e) {
            zone = DEFAULTS.zone;
        }
        return new ContractSettings(zone,
                json.has("per_day") ? Math.max(1, Math.min(list.size(), json.get("per_day").getAsInt())) : Math.min(DEFAULTS.perDay, list.size()),
                json.has("chest_coins") ? Math.max(0, json.get("chest_coins").getAsInt()) : DEFAULTS.chestCoins,
                json.has("party_range") ? Math.max(0, json.get("party_range").getAsInt()) : DEFAULTS.partyRange,
                List.copyOf(list));
    }

    /** The day number (days since 1970-01-01 in {@code zone}) at this moment. */
    public long day(long epochMillis) {
        return LocalDate.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.of(zone)).toEpochDay();
    }

    /** Minutes until the next day starts. */
    public long minutesToReset(long epochMillis) {
        ZoneId z = ZoneId.of(zone);
        ZonedDateTime now = Instant.ofEpochMilli(epochMillis).atZone(z);
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(z);
        return Math.max(1, (next.toInstant().toEpochMilli() - epochMillis + 59_999) / 60_000);
    }

    /** The contracts for a day: the same for everyone, different templates, counts rolled in their range. */
    public List<Daily> pick(long day) {
        Random random = new Random(day * 0x9E3779B97F4A7C15L + 17);
        List<Template> pool = new ArrayList<>(contracts);
        List<Daily> out = new ArrayList<>();
        int n = Math.min(perDay, pool.size());
        for (int i = 0; i < n; i++) {
            Template t = pool.remove(random.nextInt(pool.size()));
            int count = t.min() + (t.max() > t.min() ? random.nextInt(t.max() - t.min() + 1) : 0);
            out.add(new Daily(t, count));
        }
        return out;
    }
}
