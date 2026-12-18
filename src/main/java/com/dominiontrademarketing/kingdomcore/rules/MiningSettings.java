package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Mining and gems, from data/kingdom_core/kingdom_settings/mining.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 *
 * @param gemPrices    coins the Jeweler pays for one gem, by quality id (rough, polished, flawless, royal)
 * @param prices       coins the Jeweler pays for one of any other item id (ores, ingots, vanilla gems)
 * @param cutCount     how many gems of one quality make one of the next
 * @param wantedCount  how many items are on the Jeweler's wanted list each day
 * @param wantedBonus  extra percent the Jeweler pays for wanted items
 * @param wantedPool   item ids the wanted list picks from
 * @param sellAll      item ids the "Sell all" button sells (the rest sell one row at a time, so nothing useful goes by accident)
 * @param perks        mining feel: Ore Sense, vein mining, rich ore, geodes, Miner's Frenzy and the mining ranks
 * @param sockets      gem sockets on weapons and armor: how many, and what each gem does at each quality
 */
public record MiningSettings(Map<String, Integer> gemPrices, Map<String, Integer> prices, int cutCount, int wantedCount,
                             int wantedBonus, List<String> wantedPool, List<String> sellAll, Perks perks, Sockets sockets) {
    /** One in this many ore blocks is rich (sparkles, drops double). Fixed, because the client works it out too. */
    public static final int RICH_ONE_IN = 20;

    /**
     * Whether the ore block at this spot is rich. The same answer on the server (drops) and the client (sparkles),
     * from the position alone.
     */
    public static boolean rich(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ 0x5DEECE66DL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return Math.floorMod(h, RICH_ONE_IN) == 0;
    }

    /**
     * A mining rank, reached by mining {@code ores} ores. Perks add up as ranks go up.
     *
     * @param senseRadius  how far Ore Sense reaches, in blocks
     * @param geodeOneIn   one ore in this many drops a geode
     * @param frenzy       Miner's Frenzy unlocked
     * @param autoSmelt    raw metal drops come out smelted
     * @param coins        coins paid once on reaching the rank
     */
    public record Rank(String id, String name, int ores, int coins, int senseRadius, int geodeOneIn, boolean frenzy, boolean autoSmelt) {}

    /** One geode loot line: {@code item} is an item id or "gem:quality" (a random gem of that quality). */
    public record GeodeLoot(String item, int min, int max, int weight) {}

    /**
     * @param senseSeconds    how long ores stay lit after Ore Sense
     * @param senseCooldown   seconds between Ore Senses
     * @param senseMax        most ores lit at once
     * @param veinMax         most blocks one vein-mine breaks
     * @param richGeodeOneIn  one rich ore in this many drops a geode
     * @param frenzySeconds   how long Miner's Frenzy lasts
     * @param frenzyCooldown  seconds between Frenzies
     * @param frenzyLevel     Haste level during a Frenzy (1 = Haste I)
     * @param crackCost       coins the Jeweler takes to crack a geode
     */
    public record Perks(int senseSeconds, int senseCooldown, int senseMax, int veinMax, int richGeodeOneIn, int frenzySeconds,
                        int frenzyCooldown, int frenzyLevel, int crackCost, List<Rank> ranks, List<GeodeLoot> geode) {
        /** The rank a player with this many ores mined has (0 = the first). */
        public int rankIndex(long ores) {
            int best = 0;
            for (int i = 0; i < ranks.size(); i++) if (ores >= ranks.get(i).ores()) best = i;
            return best;
        }

        public Rank rank(long ores) {
            return ranks.get(rankIndex(ores));
        }

        /** The next rank, or null at the top. */
        public Rank next(long ores) {
            int i = rankIndex(ores) + 1;
            return i < ranks.size() ? ranks.get(i) : null;
        }

        /** Picks a geode loot line with a number from 0 (inclusive) to the total weight (exclusive). */
        public GeodeLoot pick(int roll) {
            int left = Math.floorMod(roll, Math.max(1, totalWeight()));
            for (GeodeLoot g : geode) {
                if (left < g.weight()) return g;
                left -= g.weight();
            }
            return geode.get(geode.size() - 1);
        }

        public int totalWeight() {
            int t = 0;
            for (GeodeLoot g : geode) t += g.weight();
            return t;
        }
    }

    /**
     * Gem sockets (part 3). Each gem does one thing in a weapon and another in armor; the four numbers are for
     * rough, polished, flawless and royal. Shares are fractions (0.05 = 5%); health, armor, toughness and regen are points.
     *
     * @param weaponSlots     sockets on a weapon
     * @param bigWeaponSlots  sockets on an Epic or Legendary weapon
     * @param armorSlots      sockets on each armor piece
     * @param weapon          gem -> values in a weapon
     * @param armor           gem -> values in armor
     */
    public record Sockets(int weaponSlots, int bigWeaponSlots, int armorSlots, Map<String, List<Double>> weapon, Map<String, List<Double>> armor) {
        /** What one gem item (e.g. "kingdom_core:flawless_ruby") gives in a weapon or in armor; 0 if it isn't a gem. */
        public double value(String gemItem, boolean inWeapon) {
            String[] g = parseGem(gemItem);
            if (g == null) return 0;
            List<Double> v = (inWeapon ? weapon : armor).get(g[0]);
            int q = QUALITIES.indexOf(g[1]);
            return v == null || q < 0 || q >= v.size() ? 0 : v.get(q);
        }
    }

    public static final Sockets DEFAULT_SOCKETS = new Sockets(1, 2, 1, Map.of(
            "ruby", List.of(0.03, 0.05, 0.08, 0.12),
            "sapphire", List.of(0.08, 0.12, 0.16, 0.22),
            "topaz", List.of(0.03, 0.05, 0.08, 0.12),
            "jade", List.of(0.02, 0.03, 0.05, 0.07),
            "onyx", List.of(0.05, 0.08, 0.12, 0.18),
            "moonstone", List.of(0.06, 0.10, 0.15, 0.22)), Map.of(
            "ruby", List.of(1.0, 2.0, 3.0, 4.0),
            "sapphire", List.of(0.5, 1.0, 1.5, 2.0),
            "topaz", List.of(0.01, 0.02, 0.03, 0.04),
            "jade", List.of(0.25, 0.5, 0.75, 1.0),
            "onyx", List.of(0.5, 1.0, 1.5, 2.0),
            "moonstone", List.of(0.03, 0.05, 0.08, 0.12)));

    public static final Perks DEFAULT_PERKS = new Perks(10, 45, 300, 16, 4, 15, 120, 3, 0, List.of(
            new Rank("novice", "Novice", 0, 0, 8, 40, false, false),
            new Rank("prospector", "Prospector", 100, 50, 10, 36, true, false),
            new Rank("delver", "Delver", 400, 150, 12, 32, true, true),
            new Rank("gemcutter", "Gemcutter", 1000, 300, 14, 28, true, true),
            new Rank("deepmaster", "Deepmaster", 2500, 600, 16, 24, true, true)), List.of(
            new GeodeLoot("gem:rough", 2, 4, 40),
            new GeodeLoot("gem:polished", 1, 2, 25),
            new GeodeLoot("gem:flawless", 1, 1, 8),
            new GeodeLoot("gem:royal", 1, 1, 1),
            new GeodeLoot("kingdom_core:raw_silver", 3, 6, 14),
            new GeodeLoot("kingdom_core:raw_deepsteel", 2, 3, 6),
            new GeodeLoot("minecraft:diamond", 1, 2, 4),
            new GeodeLoot("minecraft:amethyst_shard", 4, 8, 2)));
    /** The six gems, in display order. */
    public static final List<String> GEMS = List.of("ruby", "sapphire", "topaz", "jade", "onyx", "moonstone");
    /** Gem qualities, worst to best. */
    public static final List<String> QUALITIES = List.of("rough", "polished", "flawless", "royal");

    public static final MiningSettings DEFAULTS = new MiningSettings(defaultGemPrices(), defaultPrices(), 3, 2, 50, defaultPool(), defaultSellAll(), DEFAULT_PERKS, DEFAULT_SOCKETS);

    private static Map<String, Integer> defaultGemPrices() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("rough", 6);
        m.put("polished", 22);
        m.put("flawless", 75);
        m.put("royal", 260);
        return m;
    }

    private static Map<String, Integer> defaultPrices() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("kingdom_core:raw_silver", 4);
        m.put("kingdom_core:silver_ingot", 5);
        m.put("kingdom_core:raw_deepsteel", 9);
        m.put("kingdom_core:deepsteel_ingot", 11);
        m.put("minecraft:raw_iron", 1);
        m.put("minecraft:raw_copper", 1);
        m.put("minecraft:raw_gold", 2);
        m.put("minecraft:diamond", 15);
        m.put("minecraft:emerald", 10);
        m.put("kingdom_core:geode", 8);
        return m;
    }

    private static List<String> defaultPool() {
        List<String> l = new ArrayList<>();
        for (String g : GEMS) l.add(gemId(g, "rough"));
        l.add("kingdom_core:raw_silver");
        l.add("kingdom_core:raw_deepsteel");
        l.add("minecraft:diamond");
        return List.copyOf(l);
    }

    private static List<String> defaultSellAll() {
        List<String> l = new ArrayList<>();
        for (String g : GEMS) l.add(gemId(g, "rough"));
        l.add("kingdom_core:raw_silver");
        l.add("kingdom_core:raw_deepsteel");
        return List.copyOf(l);
    }

    private static List<String> idList(JsonObject json, String key, List<String> fallback) {
        List<String> out = new ArrayList<>();
        if (json.has(key) && json.get(key).isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray(key)) {
                String item = e.getAsString();
                if (!out.contains(item)) out.add(item);
            }
        }
        return out.isEmpty() ? fallback : List.copyOf(out);
    }

    /** The item id of a gem of this quality, like kingdom_core:polished_ruby. */
    public static String gemId(String gem, String quality) {
        return "kingdom_core:" + quality + "_" + gem;
    }

    public static MiningSettings fromJson(String id, JsonObject json) {
        Map<String, Integer> gems = new LinkedHashMap<>(DEFAULTS.gemPrices);
        if (json.has("gem_prices") && json.get("gem_prices").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("gem_prices").entrySet()) {
                if (QUALITIES.contains(e.getKey())) gems.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        Map<String, Integer> prices = new LinkedHashMap<>(DEFAULTS.prices);
        if (json.has("prices") && json.get("prices").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("prices").entrySet()) {
                prices.put(e.getKey(), Math.max(0, e.getValue().getAsInt()));
            }
        }
        List<String> pool = idList(json, "wanted_pool", DEFAULTS.wantedPool);
        int wanted = json.has("wanted_count") ? Math.max(0, json.get("wanted_count").getAsInt()) : DEFAULTS.wantedCount;
        return new MiningSettings(Map.copyOf(gems), Map.copyOf(prices),
                json.has("cut_count") ? Math.max(2, json.get("cut_count").getAsInt()) : DEFAULTS.cutCount,
                Math.min(wanted, pool.size()),
                json.has("wanted_bonus_percent") ? Math.max(0, json.get("wanted_bonus_percent").getAsInt()) : DEFAULTS.wantedBonus,
                pool, idList(json, "sell_all", DEFAULTS.sellAll),
                json.has("perks") && json.get("perks").isJsonObject() ? perks(json.getAsJsonObject("perks")) : DEFAULT_PERKS,
                json.has("sockets") && json.get("sockets").isJsonObject() ? sockets(json.getAsJsonObject("sockets")) : DEFAULT_SOCKETS);
    }

    private static Sockets sockets(JsonObject o) {
        Sockets d = DEFAULT_SOCKETS;
        return new Sockets(num(o, "weapon_slots", d.weaponSlots(), 0), num(o, "epic_weapon_slots", d.bigWeaponSlots(), 0),
                num(o, "armor_slots", d.armorSlots(), 0), gemValues(o, "weapon", d.weapon()), gemValues(o, "armor", d.armor()));
    }

    private static Map<String, List<Double>> gemValues(JsonObject o, String key, Map<String, List<Double>> fallback) {
        Map<String, List<Double>> out = new LinkedHashMap<>(fallback);
        if (o.has(key) && o.get(key).isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject(key).entrySet()) {
                if (!GEMS.contains(e.getKey()) || !e.getValue().isJsonArray()) continue;
                List<Double> v = new ArrayList<>();
                for (JsonElement x : e.getValue().getAsJsonArray()) v.add(Math.max(0, x.getAsDouble()));
                if (v.size() == QUALITIES.size()) out.put(e.getKey(), List.copyOf(v));
            }
        }
        return Map.copyOf(out);
    }

    private static int num(JsonObject o, String key, int fallback, int min) {
        return o.has(key) ? Math.max(min, o.get(key).getAsInt()) : fallback;
    }

    private static Perks perks(JsonObject o) {
        Perks d = DEFAULT_PERKS;
        List<Rank> ranks = new ArrayList<>();
        if (o.has("ranks") && o.get("ranks").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("ranks")) {
                JsonObject r = e.getAsJsonObject();
                ranks.add(new Rank(r.get("id").getAsString(), r.get("name").getAsString(), num(r, "ores", 0, 0), num(r, "coins", 0, 0),
                        num(r, "sense_radius", 8, 1), num(r, "geode_one_in", 40, 1),
                        r.has("frenzy") && r.get("frenzy").getAsBoolean(), r.has("auto_smelt") && r.get("auto_smelt").getAsBoolean()));
            }
            ranks.sort(java.util.Comparator.comparingInt(Rank::ores));
        }
        if (ranks.isEmpty() || ranks.get(0).ores() != 0) ranks = d.ranks();
        List<GeodeLoot> geode = new ArrayList<>();
        if (o.has("geode") && o.get("geode").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("geode")) {
                JsonObject g = e.getAsJsonObject();
                int min = num(g, "min", 1, 1);
                int weight = num(g, "weight", 1, 0);
                if (weight > 0) geode.add(new GeodeLoot(g.get("item").getAsString(), min, Math.max(min, num(g, "max", min, 1)), weight));
            }
        }
        if (geode.isEmpty()) geode = d.geode();
        return new Perks(num(o, "sense_seconds", d.senseSeconds(), 1), num(o, "sense_cooldown", d.senseCooldown(), 0),
                num(o, "sense_max", d.senseMax(), 1), num(o, "vein_max", d.veinMax(), 1), num(o, "rich_geode_one_in", d.richGeodeOneIn(), 1),
                num(o, "frenzy_seconds", d.frenzySeconds(), 1), num(o, "frenzy_cooldown", d.frenzyCooldown(), 0),
                num(o, "frenzy_level", d.frenzyLevel(), 1), num(o, "crack_cost", d.crackCost(), 0), List.copyOf(ranks), List.copyOf(geode));
    }

    /** The gem name ("ruby") and quality ("rough") of a gem item id, or null if it isn't one. */
    public static String[] parseGem(String itemId) {
        if (itemId == null || !itemId.startsWith("kingdom_core:")) return null;
        String path = itemId.substring("kingdom_core:".length());
        for (String q : QUALITIES) {
            if (!path.startsWith(q + "_")) continue;
            String gem = path.substring(q.length() + 1);
            if (GEMS.contains(gem)) return new String[] {gem, q};
        }
        return null;
    }

    /** The next quality up, or null for the best one. */
    public static String nextQuality(String quality) {
        int i = QUALITIES.indexOf(quality);
        return i < 0 || i + 1 >= QUALITIES.size() ? null : QUALITIES.get(i + 1);
    }

    /** Base coins for one of this item (no wanted bonus), or 0 if the Jeweler doesn't buy it. */
    public int basePrice(String itemId) {
        String[] gem = parseGem(itemId);
        if (gem != null) return gemPrices.getOrDefault(gem[1], 0);
        return prices.getOrDefault(itemId, 0);
    }

    /** Everything the Jeweler buys, gems first (by gem, then quality), then the other items. */
    public List<String> buys() {
        List<String> out = new ArrayList<>();
        for (String g : GEMS) for (String q : QUALITIES) if (basePrice(gemId(g, q)) > 0) out.add(gemId(g, q));
        for (Map.Entry<String, Integer> e : prices.entrySet()) if (e.getValue() > 0 && !out.contains(e.getKey())) out.add(e.getKey());
        return out;
    }

    /** The wanted list for a day: the same for everyone, no repeats. */
    public List<String> wanted(long day) {
        Random random = new Random(day * 0x2545F4914F6CDD1DL + 31);
        List<String> pool = new ArrayList<>(wantedPool);
        List<String> out = new ArrayList<>();
        while (out.size() < wantedCount && !pool.isEmpty()) out.add(pool.remove(random.nextInt(pool.size())));
        return out;
    }

    /** Coins for one of this item on that day (wanted items pay the bonus, rounded down). */
    public int price(String itemId, long day) {
        int base = basePrice(itemId);
        if (base <= 0) return 0;
        return wanted(day).contains(itemId) ? base * (100 + wantedBonus) / 100 : base;
    }
}
