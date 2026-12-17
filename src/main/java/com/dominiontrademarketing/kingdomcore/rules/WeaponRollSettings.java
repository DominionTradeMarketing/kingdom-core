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
        String bossFloor, double critMultiplier, double shockShare, double shockRadius, int shockTargets) {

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

    public static final WeaponRollSettings DEFAULTS = new WeaponRollSettings(
            Map.of("common", new Rarity("common", "Common", "white", 1, new double[] {0, 0}, 0, 0)),
            Map.of(), Map.of(), List.of("Fine"), List.of("Trusty"), List.of(), "common", 1.5, 0.4, 4, 2);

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
        Rarity rarity = pickRarity(random, floor);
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

        String prefix;
        if (!element.isEmpty()) prefix = pick(random, elements.get(element).names());
        else if (!rolled.isEmpty()) prefix = pick(random, perks.get(rolled.keySet().iterator().next()).names());
        else if (damage >= (rarity.damage()[0] + rarity.damage()[1]) / 2 && damage > 0) prefix = pick(random, damageNames);
        else prefix = pick(random, plainNames);
        String title = rarity.id().equals(lastRarity()) && !legendaryTitles.isEmpty() ? pick(random, legendaryTitles) : "";
        return new Roll(rarity.id(), damage, Collections.unmodifiableMap(rolled), element, elementChance, prefix, title);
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
                (int) number(json, "shock_targets", 2));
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
