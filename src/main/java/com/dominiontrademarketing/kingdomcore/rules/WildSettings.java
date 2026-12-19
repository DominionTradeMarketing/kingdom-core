package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Wild sites and the traveler's journal, from data/kingdom_core/kingdom_settings/wild.json. All Draft numbers.
 * Plain Java so it can be unit tested.
 *
 * @param realm            the land's name, used by the journal and the arrival card
 * @param discoverRadius   a player this close to a site's cache has found the site
 * @param guardRadius      guards come out when a player who hasn't looted the site gets this close
 * @param discoverCoins    coins for finding a site
 * @param guardCooldownMinutes after the guards are beaten, this long before new ones can show up
 * @param guards           guards per site with one player (the elite counts as one)
 * @param guardsPerPlayer  more guards for each other player nearby who still hasn't looted it (at most 2 more)
 * @param eliteHealth      the elite's health multiplier
 * @param coins            coins in a guarded site's cache
 * @param coinsPerTier     ... plus this per enemy tier past 1
 * @param quietCoins       coins in a site without guards
 * @param quietCoinsPerTier ... plus this per enemy tier past 1
 * @param weaponChance     chance a guarded cache also holds a rolled weapon
 * @param weaponChancePerTier ... plus this per enemy tier past 1
 * @param sites            the kinds of site, by id (the structure template's name)
 * @param pages            journal pages, in the order the journal lists them
 */
public record WildSettings(String realm, int discoverRadius, int guardRadius, int discoverCoins, int guardCooldownMinutes,
        int guards, int guardsPerPlayer, double eliteHealth, int coins, int coinsPerTier, int quietCoins, int quietCoinsPerTier,
        double weaponChance, double weaponChancePerTier, Map<String, Site> sites, List<Page> pages) {

    /** A guard: an entity id, the enemy tier it starts at, and a name (elites only). */
    public record Guard(String id, int minTier, String name) {}

    /**
     * One kind of site.
     *
     * @param name   what players see, like "Bandit Camp"
     * @param text   one line about it, shown when it's found
     * @param loot   loot table rolled into each player's share
     * @param guards ordinary guards (empty for quiet sites like shrines)
     * @param elites the strongest one that fits the tier leads the guards
     * @param pages  journal pages this site gives first (then the general ones)
     * @param layers for underground finds (built in caves by code, no structure): weight per depth layer id
     *               ("shallows", "hollows", "deeprock", "abyss"); empty for surface sites
     */
    public record Site(String id, String name, String text, String loot, List<Guard> guards, List<Guard> elites, List<String> pages,
            Map<String, Integer> layers) {
        public boolean guarded() {
            return !guards.isEmpty();
        }

        /** An underground find: built in caves as players explore them, not a worldgen structure. */
        public boolean underground() {
            return !layers.isEmpty();
        }

        /** This find's weight in a depth layer (0 = never there). */
        public int weight(String layer) {
            return layers.getOrDefault(layer, 0);
        }

        public List<Guard> guardsAt(int tier) {
            return guards.stream().filter(g -> g.minTier() <= tier).toList();
        }

        @Nullable
        public Guard eliteAt(int tier) {
            Guard best = null;
            for (Guard g : elites) if (g.minTier() <= tier) best = g;
            return best;
        }
    }

    /** A journal page. {@code where} says where to look for it while it's still missing. */
    public record Page(String id, String title, String text, String where) {}

    public static final WildSettings DEFAULTS = new WildSettings("Valemark", 24, 28, 10, 30, 3, 1, 1.8, 25, 15, 10, 5,
            0.15, 0.05, Map.of(), List.of());

    public static WildSettings fromJson(String id, JsonObject json) {
        Map<String, Site> sites = new LinkedHashMap<>();
        if (json.has("sites")) {
            for (JsonElement e : json.getAsJsonArray("sites")) {
                JsonObject s = e.getAsJsonObject();
                String sid = s.get("id").getAsString();
                List<String> pages = new ArrayList<>();
                if (s.has("pages")) for (JsonElement p : s.getAsJsonArray("pages")) pages.add(p.getAsString());
                Map<String, Integer> layers = new LinkedHashMap<>();
                if (s.has("layers")) {
                    for (var l : s.getAsJsonObject("layers").entrySet()) {
                        int w = l.getValue().getAsInt();
                        if (w > 0) layers.put(l.getKey(), w);
                    }
                }
                sites.put(sid, new Site(sid, s.get("name").getAsString(), s.has("text") ? s.get("text").getAsString() : "",
                        s.has("loot") ? s.get("loot").getAsString() : "kingdom_core:wild/" + sid,
                        guards(s.getAsJsonArray("guards")), guards(s.getAsJsonArray("elites")), List.copyOf(pages), Map.copyOf(layers)));
            }
        }
        List<Page> pages = new ArrayList<>();
        if (json.has("pages")) {
            for (JsonElement e : json.getAsJsonArray("pages")) {
                JsonObject p = e.getAsJsonObject();
                pages.add(new Page(p.get("id").getAsString(), p.get("title").getAsString(), p.get("text").getAsString(),
                        p.has("where") ? p.get("where").getAsString() : ""));
            }
        }
        return new WildSettings(
                json.has("realm") ? json.get("realm").getAsString() : DEFAULTS.realm,
                json.has("discover_radius") ? Math.max(8, json.get("discover_radius").getAsInt()) : DEFAULTS.discoverRadius,
                json.has("guard_radius") ? Math.max(12, json.get("guard_radius").getAsInt()) : DEFAULTS.guardRadius,
                json.has("discover_coins") ? Math.max(0, json.get("discover_coins").getAsInt()) : DEFAULTS.discoverCoins,
                json.has("guard_cooldown_minutes") ? Math.max(1, json.get("guard_cooldown_minutes").getAsInt()) : DEFAULTS.guardCooldownMinutes,
                json.has("guards") ? Math.max(1, json.get("guards").getAsInt()) : DEFAULTS.guards,
                json.has("guards_per_player") ? Math.max(0, json.get("guards_per_player").getAsInt()) : DEFAULTS.guardsPerPlayer,
                json.has("elite_health") ? Math.max(1, json.get("elite_health").getAsDouble()) : DEFAULTS.eliteHealth,
                json.has("coins") ? Math.max(0, json.get("coins").getAsInt()) : DEFAULTS.coins,
                json.has("coins_per_tier") ? Math.max(0, json.get("coins_per_tier").getAsInt()) : DEFAULTS.coinsPerTier,
                json.has("quiet_coins") ? Math.max(0, json.get("quiet_coins").getAsInt()) : DEFAULTS.quietCoins,
                json.has("quiet_coins_per_tier") ? Math.max(0, json.get("quiet_coins_per_tier").getAsInt()) : DEFAULTS.quietCoinsPerTier,
                json.has("weapon_chance") ? clamp01(json.get("weapon_chance").getAsDouble()) : DEFAULTS.weaponChance,
                json.has("weapon_chance_per_tier") ? clamp01(json.get("weapon_chance_per_tier").getAsDouble()) : DEFAULTS.weaponChancePerTier,
                Map.copyOf(sites), List.copyOf(pages));
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static List<Guard> guards(@Nullable JsonArray array) {
        List<Guard> out = new ArrayList<>();
        if (array == null) return List.of();
        for (JsonElement e : array) {
            JsonObject g = e.getAsJsonObject();
            out.add(new Guard(g.get("id").getAsString(), g.has("min_tier") ? Math.max(1, g.get("min_tier").getAsInt()) : 1,
                    g.has("name") ? g.get("name").getAsString() : ""));
        }
        return List.copyOf(out);
    }

    /** Underground finds. */
    public List<Site> underground() {
        return sites.values().stream().filter(Site::underground).toList();
    }

    /** Surface sites (worldgen structures). */
    public List<Site> surface() {
        return sites.values().stream().filter(s -> !s.underground()).toList();
    }

    @Nullable
    public Site site(String id) {
        return sites.get(id);
    }

    @Nullable
    public Page page(String id) {
        return pages.stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    /** Coins in one player's share of a site at this tier. */
    public int cacheCoins(Site site, int tier) {
        int t = Math.max(0, tier - 1);
        return site.guarded() ? coins + coinsPerTier * t : quietCoins + quietCoinsPerTier * t;
    }

    /** Chance a guarded site's share holds a rolled weapon at this tier (never for quiet sites). */
    public double weaponChance(Site site, int tier) {
        return site.guarded() ? Math.min(1, weaponChance + weaponChancePerTier * Math.max(0, tier - 1)) : 0;
    }

    /** How many guards come out for this many players who still want the loot. */
    public int guardCount(int players) {
        return guards + guardsPerPlayer * Math.min(2, Math.max(0, players - 1));
    }

    /**
     * The next journal page for a player who looted {@code site}: the first missing page of the site's own pages, then
     * the first missing page that no site lists (the wilds' general pages). Null when there's nothing new.
     */
    @Nullable
    public Page nextPage(Site site, java.util.Set<String> have) {
        for (String id : site.pages()) {
            Page p = page(id);
            if (p != null && !have.contains(id)) return p;
        }
        java.util.Set<String> listed = new java.util.HashSet<>();
        for (Site s : sites.values()) listed.addAll(s.pages());
        for (Page p : pages) {
            if (!have.contains(p.id()) && !listed.contains(p.id()) && !p.id().equals(ARRIVAL)) return p;
        }
        return null;
    }

    /** The page every traveler starts with. */
    public static final String ARRIVAL = "arrival";
}
