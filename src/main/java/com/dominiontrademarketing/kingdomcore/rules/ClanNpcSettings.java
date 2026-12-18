package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Clan NPCs, wages, expeditions and companion training, from data/kingdom_core/kingdom_settings/clan_npcs.json.
 * All Draft numbers.
 */
public record ClanNpcSettings(Map<String, Role> roles, Map<String, Double> merchantPrices, int blessingMinutes,
                              int blessingCooldownMinutes, List<Expedition> expeditions, Training training) {

    /**
     * @param name     shown name
     * @param building module the NPC works in (must be built to hire)
     * @param level    lowest building level
     * @param hire     clan coins to hire
     * @param wage     clan coins a week
     * @param slot     true if it takes an NPC slot (the Steward doesn't)
     * @param max      how many can be hired
     * @param boosts   module whose production this worker doubles, or empty
     * @param skin     texture for the NPC
     * @param hand     item it holds
     * @param job      one line on what it does
     */
    public record Role(String id, String name, String building, int level, long hire, long wage, boolean slot, int max,
                       String boosts, String skin, String hand, String job) {}

    /**
     * A timed trip to a beaten boss's lands. Guards go, the clan stock gets the loot when they're back.
     *
     * @param boss  boss id a clan member must have beaten
     * @param hours how long it takes
     * @param loot  item id to count brought back
     */
    /** {@code mapX}, {@code mapY}: where its flag sits on the painted expedition map, 0..1 across and down (-1 = not on it). */
    public record Expedition(String boss, String name, double hours, Map<String, Integer> loot, double mapX, double mapY) {
        public Expedition(String boss, String name, double hours, Map<String, Integer> loot) {
            this(boss, name, hours, loot, -1, -1);
        }

        public boolean onMap() {
            return mapX >= 0 && mapY >= 0;
        }
    }

    /**
     * Companion training at the Barracks or Training Grounds.
     *
     * @param maxLevel       highest companion level
     * @param minutesPerLevel training time for each level at the Barracks (Training Grounds is faster)
     * @param coinsPerLevel  personal coins for each level
     * @param groundsSpeed   how many times faster the Training Grounds is (and with a Trainer, again)
     * @param healthPerLevel extra max health share per level above 1
     * @param powerPerLevel  extra ability strength share per level above 1
     * @param empoweredLevel level where the ability gets its stronger form
     */
    public record Training(int maxLevel, int minutesPerLevel, long coinsPerLevel, double groundsSpeed,
                           double healthPerLevel, double powerPerLevel, int empoweredLevel) {
        public static final Training DEFAULTS = new Training(5, 20, 100, 2, 0.2, 0.2, 3);

        /** Minutes to train from {@code level} to the next level at this place. */
        public int minutes(int level, boolean grounds, boolean trainer) {
            double m = minutesPerLevel * level;
            if (grounds) m /= groundsSpeed;
            if (trainer) m /= 2;
            return (int) Math.max(1, Math.round(m));
        }

        public long coins(int level) {
            return coinsPerLevel * level;
        }

        public double health(int level) {
            return 1 + healthPerLevel * Math.max(0, level - 1);
        }

        public double power(int level) {
            return 1 + powerPerLevel * Math.max(0, level - 1);
        }
    }

    public static final ClanNpcSettings DEFAULTS = new ClanNpcSettings(Map.of(), Map.of(), 10, 30, List.of(), Training.DEFAULTS);

    public static ClanNpcSettings fromJson(String id, JsonObject json) {
        Map<String, Role> roles = new LinkedHashMap<>();
        if (json.has("roles")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("roles").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                roles.put(e.getKey(), new Role(e.getKey(), str(o, "name", e.getKey()), str(o, "building", "keep"),
                        o.has("level") ? Math.max(1, o.get("level").getAsInt()) : 1,
                        o.has("hire") ? Math.max(0, o.get("hire").getAsLong()) : 0,
                        o.has("wage") ? Math.max(0, o.get("wage").getAsLong()) : 0,
                        !o.has("slot") || o.get("slot").getAsBoolean(),
                        o.has("max") ? Math.max(1, o.get("max").getAsInt()) : 1,
                        str(o, "boosts", ""), str(o, "skin", "minecraft:textures/entity/player/wide/steve.png"),
                        str(o, "hand", "minecraft:air"), str(o, "job", "")));
            }
        }
        Map<String, Double> prices = new LinkedHashMap<>();
        if (json.has("merchant_prices")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("merchant_prices").entrySet()) prices.put(e.getKey(), e.getValue().getAsDouble());
        }
        List<Expedition> trips = new ArrayList<>();
        if (json.has("expeditions")) {
            for (JsonElement e : json.getAsJsonArray("expeditions")) {
                JsonObject o = e.getAsJsonObject();
                Map<String, Integer> loot = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> l : o.getAsJsonObject("loot").entrySet()) loot.put(l.getKey(), l.getValue().getAsInt());
                double mx = -1, my = -1;
                if (o.has("map")) {
                    JsonArray at = o.getAsJsonArray("map");
                    mx = at.get(0).getAsDouble();
                    my = at.get(1).getAsDouble();
                }
                trips.add(new Expedition(o.get("boss").getAsString(), str(o, "name", o.get("boss").getAsString()),
                        o.get("hours").getAsDouble(), Collections.unmodifiableMap(loot), mx, my));
            }
        }
        Training t = Training.DEFAULTS;
        if (json.has("training")) {
            JsonObject o = json.getAsJsonObject("training");
            t = new Training(
                    o.has("max_level") ? o.get("max_level").getAsInt() : t.maxLevel(),
                    o.has("minutes_per_level") ? o.get("minutes_per_level").getAsInt() : t.minutesPerLevel(),
                    o.has("coins_per_level") ? o.get("coins_per_level").getAsLong() : t.coinsPerLevel(),
                    o.has("grounds_speed") ? o.get("grounds_speed").getAsDouble() : t.groundsSpeed(),
                    o.has("health_per_level") ? o.get("health_per_level").getAsDouble() : t.healthPerLevel(),
                    o.has("power_per_level") ? o.get("power_per_level").getAsDouble() : t.powerPerLevel(),
                    o.has("empowered_level") ? o.get("empowered_level").getAsInt() : t.empoweredLevel());
        }
        return new ClanNpcSettings(Collections.unmodifiableMap(roles), Collections.unmodifiableMap(prices),
                json.has("blessing_minutes") ? json.get("blessing_minutes").getAsInt() : 10,
                json.has("blessing_cooldown_minutes") ? json.get("blessing_cooldown_minutes").getAsInt() : 30,
                Collections.unmodifiableList(trips), t);
    }

    private static String str(JsonObject o, String k, String fallback) {
        return o.has(k) ? o.get(k).getAsString() : fallback;
    }

    public Expedition expedition(String boss) {
        for (Expedition e : expeditions) if (e.boss().equals(boss)) return e;
        return null;
    }

    /**
     * Why a clan can't hire this role now, or null if it can.
     *
     * @param buildingLevel highest level of the role's building the clan has, 0 if none
     * @param hiredOfRole   how many of this role are hired already
     * @param slotsUsed     NPC slots taken
     * @param slots         NPC slots at the clan's tier
     * @param bank          coins that can pay: the clan bank plus the hiring King's own coins
     */
    public String hireProblem(String roleId, int buildingLevel, int hiredOfRole, int slotsUsed, int slots, long bank,
                              java.util.function.Function<String, String> buildingName) {
        Role r = roles.get(roleId);
        if (r == null) return "There's no NPC called " + roleId + ".";
        if (!r.slot()) return "The " + r.name() + " comes with the " + buildingName.apply(r.building()) + ".";
        if (buildingLevel <= 0) return "Build a " + buildingName.apply(r.building()) + " first.";
        if (buildingLevel < r.level()) return "The " + r.name() + " needs a level " + KingdomRomans.of(r.level()) + " " + buildingName.apply(r.building()) + ".";
        if (hiredOfRole >= r.max()) return r.max() == 1 ? "You already have a " + r.name() + "." : "You already have " + r.max() + " " + r.name() + "s.";
        if (slotsUsed >= slots) return "All " + slots + " NPC slots are taken. Each kingdom tier adds one.";
        if (bank < r.hire()) return "Hiring a " + r.name() + " costs " + r.hire() + " coins: the bank and your own coins have " + bank
                + ". Deposit with the Steward or earn " + (r.hire() - bank) + " more.";
        return null;
    }

    // ------------------------------------------------------------ wages

    /** Weeks since 1970 with weeks starting Monday 00:00 UTC. Wages are due once per week. */
    public static long weekOf(long epochMillis) {
        // 1970-01-01 was a Thursday; shift so weeks start on Monday
        long days = Math.floorDiv(epochMillis, 86_400_000L) + 3;
        return Math.floorDiv(days, 7);
    }

    /**
     * What happens on a wage day.
     *
     * @param bank        clan coins
     * @param wages       total wages of every hired NPC
     * @param activeWeek  true if any clan member played since the last wage day
     * @return coins to take, or -1 when the clan can't pay (NPCs stop working), or 0 when wages are paused
     */
    public static long wageDue(long bank, long wages, boolean activeWeek) {
        if (!activeWeek || wages <= 0) return 0;
        return bank >= wages ? wages : -1;
    }

    /** Coins the Merchant pays for {@code count} of an item (rounded down), or 0 if he doesn't buy it. */
    public long sellValue(String item, int count) {
        Double each = merchantPrices.get(item);
        return each == null ? 0 : (long) Math.floor(each * count);
    }
}
