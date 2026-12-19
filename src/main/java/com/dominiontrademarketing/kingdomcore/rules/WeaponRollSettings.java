package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Random weapon rolls, from data/kingdom_core/kingdom_settings/weapon_rolls.json. All numbers are Draft.
 * Every weapon gets a rarity, a damage roll, some perks and maybe an element the first time a player holds it,
 * so no two weapons are quite the same. Rolls are only ever upgrades over the plain weapon, never downsides.
 * Plain Java (no Minecraft types), so it can be unit tested.
 */
public record WeaponRollSettings(Map<String, Rarity> rarities, Map<String, Perk> perks, Map<String, Element> elements,
        List<String> damageNames, List<String> plainNames, List<String> legendaryTitles,
        String bossFloor, double critMultiplier, double shockShare, double shockRadius, int shockTargets, Reforge reforge) {

    /** Perk ids the code knows how to apply. */
    public static final List<String> PERK_IDS = List.of("speed", "crit", "leech", "reach");
    /** Element ids the code knows how to apply. */
    public static final List<String> ELEMENT_IDS = List.of("fire", "frost", "venom", "shock");

    /**
     * @param color         a Minecraft text color name (white, green, aqua, light_purple, gold...)
     * @param weight        how often this rarity rolls, relative to the others
     * @param damage        bonus damage share range, e.g. [0.05, 0.12] is +5% to +12%
     * @param perks         how many different perks it gets
     * @param elementChance chance it gets an element (0 to 1)
     */
    public record Rarity(String id, String name, String color, double weight, double[] damage, int perks, double elementChance) {}

    /**
     * @param range     value range (speed, crit and leech are shares; reach is blocks)
     * @param meleeOnly bows and staffs can't get it
     * @param names     name prefixes the weapon can get from this perk
     */
    public record Perk(String id, double[] range, boolean meleeOnly, List<String> names) {}

    /** @param chance chance per hit to trigger, as a range the weapon rolls in */
    public record Element(String id, double[] chance, List<String> names) {}

    /** One finished roll. {@code element} is "" for none, {@code title} is "" unless legendary. */
    public record Roll(String rarity, double damage, Map<String, Double> perks, String element, double elementChance,
            String prefix, String title) {}

    /** What raising a weapon to a rarity costs, and the player level it needs. */
    public record Raise(int coins, int level) {}

    /**
     * Reforging at a Blacksmith (Draft numbers). A reforge makes {@code offers} new versions of the weapon at the same
     * rarity; the player takes one or keeps their own, so a weapon never gets worse by accident. Raising rarity is a
     * separate, sure thing: it keeps everything the weapon has and adds the new rarity's extras.
     *
     * @param offers how many new versions one reforge shows
     * @param cost   coins per reforge, by the weapon's rarity id
     * @param raise  cost and level to raise a weapon TO a rarity id (a rarity not listed can't be bought)
     */
    public record Reforge(int offers, Map<String, Integer> cost, Map<String, Raise> raise) {
        public static final Reforge DEFAULTS = new Reforge(2, Map.of(), Map.of());

        public int cost(String rarity) {
            return cost.getOrDefault(rarity, 0);
        }
    }

    public static final WeaponRollSettings DEFAULTS = new WeaponRollSettings(
            Map.of("common", new Rarity("common", "Common", "white", 1, new double[] {0, 0}, 0, 0)),
            Map.of(), Map.of(), List.of("Fine"), List.of("Trusty"), List.of(), "common", 1.5, 0.4, 4, 2, Reforge.DEFAULTS);

    public List<String> rarityOrder() {
        return new ArrayList<>(rarities.keySet());
    }

    /** Position of a rarity, lowest first, or -1. */
    public int rank(String rarity) {
        return rarityOrder().indexOf(rarity);
    }

    @Nullable
    public Rarity rarity(String id) {
        return rarities.get(id);
    }

    /**
     * Rolls a weapon. {@code floor} is the lowest rarity allowed (or null for any); {@code melee} false keeps
     * melee-only perks off bows and staffs.
     */
    public Roll roll(Random random, @Nullable String floor, boolean melee) {
        return roll(random, pickRarity(random, floor), melee);
    }

    /** Rolls a weapon of exactly this rarity (an unknown id falls back to the lowest rarity). */
    public Roll rollExact(Random random, String rarityId, boolean melee) {
        Rarity rarity = rarities.get(rarityId);
        return roll(random, rarity == null ? rarities.values().iterator().next() : rarity, melee);
    }

    private Roll roll(Random random, Rarity rarity, boolean melee) {
        double damage = between(random, rarity.damage());

        List<Perk> pool = new ArrayList<>();
        for (Perk p : perks.values()) if (melee || !p.meleeOnly()) pool.add(p);
        Collections.shuffle(pool, random);
        Map<String, Double> rolled = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(rarity.perks(), pool.size()); i++) rolled.put(pool.get(i).id(), between(random, pool.get(i).range()));

        String element = "";
        double elementChance = 0;
        if (!elements.isEmpty() && random.nextDouble() < rarity.elementChance()) {
            List<Element> all = new ArrayList<>(elements.values());
            Element e = all.get(random.nextInt(all.size()));
            element = e.id();
            elementChance = between(random, e.chance());
        }

        String prefix = prefix(random, rarity, damage, rolled, element);
        String title = rarity.id().equals(lastRarity()) && !legendaryTitles.isEmpty() ? pick(random, legendaryTitles) : "";
        return new Roll(rarity.id(), damage, Collections.unmodifiableMap(rolled), element, elementChance, prefix, title);
    }

    /** The name a roll earns: its element first, else its first perk, else a word for strong or plain damage. */
    private String prefix(Random random, Rarity rarity, double damage, Map<String, Double> rolled, String element) {
        if (!element.isEmpty()) return pick(random, elements.get(element).names());
        if (!rolled.isEmpty()) return pick(random, perks.get(rolled.keySet().iterator().next()).names());
        if (damage >= (rarity.damage()[0] + rarity.damage()[1]) / 2 && damage > 0) return pick(random, damageNames);
        return pick(random, plainNames);
    }

    // ------------------------------------------------------------ reforging

    /** The rarity above this one, or null at the top (or for an unknown id). */
    @Nullable
    public String nextRarity(String rarity) {
        List<String> order = rarityOrder();
        int i = order.indexOf(rarity);
        return i < 0 || i + 1 >= order.size() ? null : order.get(i + 1);
    }

    /** True when {@code offer} beats {@code current} in nothing: no more damage, no new or stronger perk, no new or likelier element. */
    public static boolean noBetter(Roll current, Roll offer) {
        if (offer.damage() > current.damage()) return false;
        for (Map.Entry<String, Double> e : offer.perks().entrySet()) {
            Double mine = current.perks().get(e.getKey());
            if (mine == null || e.getValue() > mine) return false;
        }
        if (offer.element().isEmpty()) return true;
        return offer.element().equals(current.element()) && offer.elementChance() <= current.elementChance();
    }

    /**
     * The new versions a Blacksmith offers for one reforge: same rarity (and the same legendary title, it is the
     * weapon's name), each different from the others, and each better than {@code current} in at least one thing
     * whenever the rarity leaves room for that. The player takes one or keeps {@code current}.
     */
    public List<Roll> offers(Roll current, Random random, boolean melee) {
        List<Roll> out = new ArrayList<>();
        for (int n = 0; n < Math.max(1, reforge.offers()); n++) {
            Roll pick = null;
            for (int tries = 0; tries < 40; tries++) {
                Roll r = rollExact(random, current.rarity(), melee);
                if (!current.title().isEmpty()) r = new Roll(r.rarity(), r.damage(), r.perks(), r.element(), r.elementChance(), r.prefix(), current.title());
                pick = r;
                if (!noBetter(current, r) && !sameStats(out, r)) break;
            }
            out.add(pick);
        }
        return out;
    }

    private static boolean sameStats(List<Roll> list, Roll r) {
        for (Roll o : list) {
            if (o.damage() == r.damage() && o.perks().equals(r.perks()) && o.element().equals(r.element()) && o.elementChance() == r.elementChance()) return true;
        }
        return false;
    }

    /**
     * The weapon one rarity higher, or null at the top. Nothing is lost: damage moves to the same spot in the new
     * rarity's range (never down), every perk and the element stay, and the new rarity's extra perks are added. A
     * weapon with no element gets the new rarity's chance at one. The same {@code random} seed gives the same result,
     * so the Blacksmith can show exactly what the player will get before they pay.
     */
    @Nullable
    public Roll raise(Roll current, Random random, boolean melee) {
        String nextId = nextRarity(current.rarity());
        if (nextId == null) return null;
        Rarity from = rarities.get(current.rarity());
        Rarity to = rarities.get(nextId);
        double width = from.damage()[1] - from.damage()[0];
        double spot = width <= 0 ? 0.5 : Math.max(0, Math.min(1, (current.damage() - from.damage()[0]) / width));
        double damage = Math.max(current.damage(), Math.round((to.damage()[0] + spot * (to.damage()[1] - to.damage()[0])) * 1000) / 1000.0);

        Map<String, Double> kept = new LinkedHashMap<>(current.perks());
        List<Perk> pool = new ArrayList<>();
        for (Perk p : perks.values()) if ((melee || !p.meleeOnly()) && !kept.containsKey(p.id())) pool.add(p);
        Collections.shuffle(pool, random);
        for (int i = 0; i < pool.size() && kept.size() < to.perks(); i++) kept.put(pool.get(i).id(), between(random, pool.get(i).range()));

        String element = current.element();
        double elementChance = current.elementChance();
        if (element.isEmpty() && !elements.isEmpty() && random.nextDouble() < to.elementChance()) {
            List<Element> all = new ArrayList<>(elements.values());
            Element e = all.get(random.nextInt(all.size()));
            element = e.id();
            elementChance = between(random, e.chance());
        }

        // a plain weapon earns a new name from what it gained; a named one keeps its name
        boolean wasPlain = current.perks().isEmpty() && current.element().isEmpty();
        boolean gainedElement = current.element().isEmpty() && !element.isEmpty();
        String prefix = wasPlain || gainedElement || current.prefix().isEmpty() ? prefix(random, to, damage, kept, element) : current.prefix();
        String title = !current.title().isEmpty() ? current.title()
                : to.id().equals(lastRarity()) && !legendaryTitles.isEmpty() ? pick(random, legendaryTitles) : "";
        return new Roll(to.id(), damage, Collections.unmodifiableMap(kept), element, elementChance, prefix, title);
    }

    private String lastRarity() {
        List<String> order = rarityOrder();
        return order.get(order.size() - 1);
    }

    private Rarity pickRarity(Random random, @Nullable String floor) {
        List<Rarity> order = new ArrayList<>(rarities.values());
        int from = floor == null ? 0 : Math.max(0, rank(floor));
        double total = 0;
        for (int i = from; i < order.size(); i++) total += order.get(i).weight();
        double r = random.nextDouble() * total;
        for (int i = from; i < order.size(); i++) {
            r -= order.get(i).weight();
            if (r < 0) return order.get(i);
        }
        return order.get(order.size() - 1);
    }

    private static double between(Random random, double[] range) {
        double v = range[0] + random.nextDouble() * (range[1] - range[0]);
        return Math.round(v * 1000) / 1000.0;
    }

    private static String pick(Random random, List<String> names) {
        return names.isEmpty() ? "" : names.get(random.nextInt(names.size()));
    }

    public static WeaponRollSettings fromJson(String id, JsonObject json) {
        Map<String, Rarity> rarities = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("rarities").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            Rarity r = new Rarity(e.getKey(), o.get("name").getAsString(), o.get("color").getAsString(), o.get("weight").getAsDouble(),
                    range(o, "damage", e.getKey()), o.get("perks").getAsInt(), o.get("element_chance").getAsDouble());
            if (r.weight() <= 0) throw new IllegalArgumentException("rarity " + r.id() + ": weight must be above 0");
            if (r.perks() < 0 || r.elementChance() < 0 || r.elementChance() > 1) throw new IllegalArgumentException("rarity " + r.id() + ": bad perks or element_chance");
            rarities.put(r.id(), r);
        }
        if (rarities.isEmpty()) throw new IllegalArgumentException("needs at least one rarity");
        Map<String, Perk> perks = new LinkedHashMap<>();
        if (json.has("perks")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("perks").entrySet()) {
                if (!PERK_IDS.contains(e.getKey())) throw new IllegalArgumentException("unknown perk " + e.getKey() + " (known: " + PERK_IDS + ")");
                JsonObject o = e.getValue().getAsJsonObject();
                perks.put(e.getKey(), new Perk(e.getKey(), range(o, "range", e.getKey()), o.has("melee_only") && o.get("melee_only").getAsBoolean(), strings(o, "names")));
            }
        }
        Map<String, Element> elements = new LinkedHashMap<>();
        if (json.has("elements")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("elements").entrySet()) {
                if (!ELEMENT_IDS.contains(e.getKey())) throw new IllegalArgumentException("unknown element " + e.getKey() + " (known: " + ELEMENT_IDS + ")");
                JsonObject o = e.getValue().getAsJsonObject();
                double[] chance = range(o, "chance", e.getKey());
                if (chance[1] > 1) throw new IllegalArgumentException("element " + e.getKey() + ": chance is at most 1");
                elements.put(e.getKey(), new Element(e.getKey(), chance, strings(o, "names")));
            }
        }
        String floor = json.has("boss_floor") ? json.get("boss_floor").getAsString() : rarities.keySet().iterator().next();
        if (!rarities.containsKey(floor)) throw new IllegalArgumentException("boss_floor " + floor + " is not a rarity");
        return new WeaponRollSettings(Collections.unmodifiableMap(rarities), Collections.unmodifiableMap(perks), Collections.unmodifiableMap(elements),
                strings(json, "damage_names"), strings(json, "plain_names"), strings(json, "legendary_titles"), floor,
                number(json, "crit_multiplier", 1.5), number(json, "shock_share", 0.4), number(json, "shock_radius", 4),
                (int) number(json, "shock_targets", 2), reforge(json, rarities));
    }

    private static Reforge reforge(JsonObject json, Map<String, Rarity> rarities) {
        if (!json.has("reforge")) return Reforge.DEFAULTS;
        JsonObject o = json.getAsJsonObject("reforge");
        int offers = (int) number(o, "offers", 2);
        if (offers < 1 || offers > 4) throw new IllegalArgumentException("reforge: offers must be 1 to 4");
        Map<String, Integer> cost = new LinkedHashMap<>();
        if (o.has("cost")) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("cost").entrySet()) {
                if (!rarities.containsKey(e.getKey())) throw new IllegalArgumentException("reforge cost: " + e.getKey() + " is not a rarity");
                if (e.getValue().getAsInt() < 0) throw new IllegalArgumentException("reforge cost: " + e.getKey() + " is below 0");
                cost.put(e.getKey(), e.getValue().getAsInt());
            }
        }
        Map<String, Raise> raise = new LinkedHashMap<>();
        if (o.has("raise")) {
            String lowest = rarities.keySet().iterator().next();
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("raise").entrySet()) {
                if (!rarities.containsKey(e.getKey()) || e.getKey().equals(lowest)) {
                    throw new IllegalArgumentException("reforge raise: " + e.getKey() + " is not a rarity a weapon can be raised to");
                }
                JsonObject r = e.getValue().getAsJsonObject();
                Raise v = new Raise(r.get("coins").getAsInt(), r.has("level") ? r.get("level").getAsInt() : 1);
                if (v.coins() < 0 || v.level() < 1) throw new IllegalArgumentException("reforge raise " + e.getKey() + ": bad coins or level");
                raise.put(e.getKey(), v);
            }
        }
        return new Reforge(offers, Collections.unmodifiableMap(cost), Collections.unmodifiableMap(raise));
    }

    private static double[] range(JsonObject o, String key, String owner) {
        JsonArray a = o.getAsJsonArray(key);
        double[] r = {a.get(0).getAsDouble(), a.get(1).getAsDouble()};
        if (r[0] < 0 || r[1] < r[0]) throw new IllegalArgumentException(owner + ": " + key + " must be [low, high] with 0 <= low <= high");
        return r;
    }

    private static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        if (o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) out.add(e.getAsString());
        return Collections.unmodifiableList(out);
    }

    private static double number(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }
}
