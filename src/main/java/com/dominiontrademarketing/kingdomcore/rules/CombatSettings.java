package com.dominiontrademarketing.kingdomcore.rules;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Combat feel, from data/kingdom_core/kingdom_settings/combat.json. All Draft numbers.
 * Plain Java (no Minecraft types), so it can be unit tested.
 *
 * <p>Times are in ticks (20 a second). Bonuses are fractions: 0.5 means +50% damage.
 */
public record CombatSettings(
        Dodge dodge,
        Stagger stagger,
        Heavy heavy,
        Combos combos,
        boolean damageNumbers) {

    /**
     * Dodge: every class, one key (tap Left Alt). {@code safeTicks}: a split second where enemy hits miss.
     * A hit dodged that way is a perfect dodge: the next hit within {@code counterTicks} deals {@code counterBonus} more.
     */
    public record Dodge(int cooldownTicks, int safeTicks, double power, int counterTicks, double counterBonus) {}

    /**
     * Stagger: player hits fill an enemy's stagger bar. Full bar = stunned for {@code ticks} and takes {@code bonus} more damage.
     * The bar's size is a share of the enemy's max health ({@code bossShare} for enemies with at least {@code bossHealth} max health).
     * After {@code decayDelayTicks} without a hit, the bar empties by {@code decayPerSecond} of its size a second.
     * After a stagger the enemy can't be staggered again for {@code immuneTicks} ({@code bossImmuneTicks} for bosses).
     * {@code weight}: how much each kind of hit fills the bar, per point of damage.
     */
    public record Stagger(double share, double bossShare, double bossHealth, double minBar, int ticks, int bossTicks,
            int immuneTicks, int bossImmuneTicks, int decayDelayTicks, double decayPerSecond, double bonus,
            Map<String, Double> weight) {}

    /**
     * Heavy attack: sneak + a fully charged attack. {@code bonus} per weapon kind (blade, heavy, light), then a cooldown.
     * Blade lunges and hits up to 2 more enemies in a line, heavy slams everything around, light adds 2 quick extra cuts.
     */
    public record Heavy(int cooldownTicks, Map<String, Double> bonus, double staggerWeight, double slamRadius,
            double lungeRange, double flurryHit) {}

    /**
     * Skill combos. Shatter: a heavy hit (heavy attack, hammer/axe, or a heavy skill) on a frozen enemy.
     * Combust: a burst skill on a burning enemy. Exposed: any hit on a staggered or stunned enemy from an assassin skill.
     * Marked: anyone hitting a glowing (marked) enemy.
     */
    public record Combos(double shatter, double combust, double exposed, double marked,
            Set<String> heavySkills, Set<String> burstSkills, Set<String> exposeSkills) {}

    public static final CombatSettings DEFAULTS = new CombatSettings(
            new Dodge(24, 10, 1.0, 40, 0.5),
            new Stagger(0.4, 0.15, 80, 6, 30, 30, 120, 400, 60, 0.25, 0.3, defaultWeights()),
            new Heavy(50, Map.of("blade", 0.6, "heavy", 0.5, "light", 0.3), 2.5, 3.0, 4.0, 0.35),
            new Combos(0.6, 0.4, 0.5, 0.15,
                    Set.of("charge", "ground_slam", "earthshatter", "whirlwind", "shield_bash"),
                    Set.of("meteor", "explosive_arrow", "chain_lightning", "fan_of_knives"),
                    Set.of("backstab", "execute", "fan_of_knives")),
            true);

    private static Map<String, Double> defaultWeights() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("heavy", 1.8);
        m.put("blade", 1.2);
        m.put("light", 0.7);
        m.put("ranged", 0.6);
        m.put("fists", 0.5);
        m.put("skill", 1.5);
        m.put("heavy_skill", 2.5);
        return Map.copyOf(m);
    }

    public static CombatSettings fromJson(String id, JsonObject json) {
        CombatSettings d = DEFAULTS;
        JsonObject o = obj(json, "dodge");
        Dodge dodge = new Dodge(
                Math.max(0, i(o, "cooldown_ticks", d.dodge.cooldownTicks)),
                Math.max(0, i(o, "safe_ticks", d.dodge.safeTicks)),
                Math.max(0, n(o, "power", d.dodge.power)),
                Math.max(0, i(o, "counter_ticks", d.dodge.counterTicks)),
                Math.max(0, n(o, "counter_bonus", d.dodge.counterBonus)));
        o = obj(json, "stagger");
        Map<String, Double> weight = new LinkedHashMap<>(d.stagger.weight);
        weight.putAll(numbers(obj(o, "weight")));
        Stagger stagger = new Stagger(
                clamp(n(o, "share", d.stagger.share), 0.01, 10),
                clamp(n(o, "boss_share", d.stagger.bossShare), 0.01, 10),
                Math.max(1, n(o, "boss_health", d.stagger.bossHealth)),
                Math.max(1, n(o, "min_bar", d.stagger.minBar)),
                Math.max(1, i(o, "ticks", d.stagger.ticks)),
                Math.max(1, i(o, "boss_ticks", d.stagger.bossTicks)),
                Math.max(0, i(o, "immune_ticks", d.stagger.immuneTicks)),
                Math.max(0, i(o, "boss_immune_ticks", d.stagger.bossImmuneTicks)),
                Math.max(0, i(o, "decay_delay_ticks", d.stagger.decayDelayTicks)),
                Math.max(0, n(o, "decay_per_second", d.stagger.decayPerSecond)),
                Math.max(0, n(o, "bonus", d.stagger.bonus)),
                Map.copyOf(weight));
        o = obj(json, "heavy");
        Map<String, Double> bonus = new LinkedHashMap<>(d.heavy.bonus);
        bonus.putAll(numbers(obj(o, "bonus")));
        Heavy heavy = new Heavy(
                Math.max(0, i(o, "cooldown_ticks", d.heavy.cooldownTicks)),
                Map.copyOf(bonus),
                Math.max(0, n(o, "stagger_weight", d.heavy.staggerWeight)),
                clamp(n(o, "slam_radius", d.heavy.slamRadius), 0, 8),
                clamp(n(o, "lunge_range", d.heavy.lungeRange), 0, 8),
                Math.max(0, n(o, "flurry_hit", d.heavy.flurryHit)));
        o = obj(json, "combos");
        Combos combos = new Combos(
                Math.max(0, n(o, "shatter", d.combos.shatter)),
                Math.max(0, n(o, "combust", d.combos.combust)),
                Math.max(0, n(o, "exposed", d.combos.exposed)),
                Math.max(0, n(o, "marked", d.combos.marked)),
                strings(o, "heavy_skills", d.combos.heavySkills),
                strings(o, "burst_skills", d.combos.burstSkills),
                strings(o, "expose_skills", d.combos.exposeSkills));
        boolean numbers = json.has("damage_numbers") ? json.get("damage_numbers").getAsBoolean() : d.damageNumbers;
        return new CombatSettings(dodge, stagger, heavy, combos, numbers);
    }

    // ------------------------------------------------------------ rules

    /** Enemies with this much max health or more count as bosses for stagger. */
    public boolean isBoss(double maxHealth) {
        return maxHealth >= stagger.bossHealth;
    }

    /** How much stagger fills an enemy's bar. */
    public double staggerBar(double maxHealth) {
        double share = isBoss(maxHealth) ? stagger.bossShare : stagger.share;
        return Math.max(stagger.minBar, maxHealth * share);
    }

    /** How much a hit of {@code damage} fills the bar, for a hit kind (heavy, blade, light, ranged, fists, skill, heavy_skill). */
    public double staggerFill(String kind, double damage, boolean heavyAttack) {
        double w = stagger.weight.getOrDefault(kind, 1.0);
        if (heavyAttack) w *= heavy.staggerWeight;
        return Math.max(0, damage) * w;
    }

    /** The bar after {@code ticksSinceHit} ticks without a hit: full until the delay, then draining. */
    public double decayed(double value, double bar, long ticksSinceHit) {
        if (ticksSinceHit <= stagger.decayDelayTicks) return value;
        double seconds = (ticksSinceHit - stagger.decayDelayTicks) / 20.0;
        return Math.max(0, value - bar * stagger.decayPerSecond * seconds);
    }

    public int staggerTicks(double maxHealth) {
        return isBoss(maxHealth) ? stagger.bossTicks : stagger.ticks;
    }

    public int immuneTicks(double maxHealth) {
        return isBoss(maxHealth) ? stagger.bossImmuneTicks : stagger.immuneTicks;
    }

    /** Heavy attack bonus for a weapon kind; 0 for kinds without a heavy attack (fists, ranged, staffs). */
    public double heavyBonus(String kind) {
        return heavy.bonus.getOrDefault(kind, 0.0);
    }

    /** Hits from these skills count as heavy (Shatter) or burst (Combust). */
    public boolean heavySkill(String skill) {
        return skill != null && combos.heavySkills.contains(skill);
    }

    public boolean burstSkill(String skill) {
        return skill != null && combos.burstSkills.contains(skill);
    }

    public boolean exposeSkill(String skill) {
        return skill != null && combos.exposeSkills.contains(skill);
    }

    // ------------------------------------------------------------ json helpers

    private static JsonObject obj(JsonObject json, String key) {
        return json != null && json.has(key) && json.get(key).isJsonObject() ? json.getAsJsonObject(key) : new JsonObject();
    }

    private static int i(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    private static double n(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static Map<String, Double> numbers(JsonObject o) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) m.put(e.getKey(), Math.max(0, e.getValue().getAsDouble()));
        return m;
    }

    private static Set<String> strings(JsonObject o, String key, Set<String> fallback) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return fallback;
        List<String> out = new java.util.ArrayList<>();
        for (JsonElement e : o.getAsJsonArray(key)) out.add(e.getAsString());
        return Set.copyOf(out);
    }
}
