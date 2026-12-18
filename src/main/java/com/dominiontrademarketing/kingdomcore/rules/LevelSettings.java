package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Player levels, from data/kingdom_core/kingdom_settings/levels.json. All Draft.
 * No skill points (person 2026-12-17): every level makes you a little stronger on its own, and every few levels a
 * milestone hands out a reward or a new power automatically, like Diablo III's and FFXIV's level unlocks.
 * Plain Java so it can be unit tested.
 */
public record LevelSettings(
        int xpBase, int xpStep, int xpMax, int lateFrom, int lateStep,
        int statCap, double damagePerLevel, int heartsEvery, double speedPerLevel,
        Map<String, Double> xp,
        int[] ringLevels,
        int postCapEvery, int postCapCoins,
        List<Milestone> milestones,
        Map<String, Double> powers,
        List<Rank> ranks) {

    /** The powers a milestone can unlock. */
    public static final Set<String> POWERS = Set.of("second_wind", "lifesteal", "executioner", "aura", "battle_fury", "heroic_leap", "gold_aura");

    /**
     * A milestone: reached at {@code level}, pays {@code coins}, may give a rolled weapon no lower than
     * {@code weapon} (a rarity id, "" for none) and may unlock {@code power} ("" for none).
     */
    public record Milestone(int level, String name, String desc, int coins, String weapon, String power) {}

    /** A level rank shown in front of names (tab list, chat, name tags): from {@code from} up to the next rank. */
    public record Rank(int from, String name, int color) {}

    /** Picked by the person 2026-12-18: six ranks, ten levels each, Legend from 50 on. */
    public static final List<Rank> DEFAULT_RANKS = List.of(
            new Rank(1, "Wanderer", 0xAAAAAA), new Rank(10, "Adventurer", 0x55FF55), new Rank(20, "Veteran", 0x55FFFF),
            new Rank(30, "Champion", 0xD27CFF), new Rank(40, "Hero", 0xFFA030), new Rank(50, "Legend", 0xFFD84A));

    public static final LevelSettings DEFAULTS = new LevelSettings(150, 50, 2600, 0, 0, 50, 0.02, 5, 0.006, Map.of(),
            new int[] {1, 10, 20, 30, 40}, 5, 250, List.of(), Map.of(), DEFAULT_RANKS);

    /** The rank for a level: the highest one whose {@code from} it has reached (the first rank below that). */
    public Rank rank(int level) {
        Rank best = ranks.get(0);
        for (Rank r : ranks) if (level >= r.from()) best = r;
        return best;
    }

    /**
     * XP needed to go from {@code level} to the next. Past {@code lateFrom} each level adds {@code lateStep} more on
     * top of the normal step, so the early game stays quick and the late game stretches out (person 2026-12-18:
     * about 25 hours from Lv 1 to the Snow Queen). A {@code lateStep} of 0 turns the late curve off.
     */
    public long need(int level) {
        long n = (long) xpBase + (long) xpStep * Math.max(0, level - 1);
        if (lateStep > 0 && lateFrom > 0) n += (long) lateStep * Math.max(0, level - lateFrom);
        return Math.max(1, Math.min(xpMax, n));
    }

    /** XP needed in all to reach {@code level} from level 1. */
    public long total(int level) {
        long sum = 0;
        for (int l = 1; l < level; l++) sum += need(l);
        return sum;
    }

    /** Damage multiplier for a level: +{@code damagePerLevel} per level past 1, up to the stat cap. */
    public double damageMultiplier(int level) {
        return 1 + damagePerLevel * (Math.min(level, statCap) - 1);
    }

    /** Walking speed bonus for a level (a share of base speed): +{@code speedPerLevel} per level past 1, up to the cap. */
    public double speedBonus(int level) {
        return speedPerLevel * (Math.min(level, statCap) - 1);
    }

    /** Extra hearts for a level: one every {@code heartsEvery} levels, up to the stat cap. */
    public int bonusHearts(int level) {
        return heartsEvery <= 0 ? 0 : Math.min(level, statCap) / heartsEvery;
    }

    /** An XP amount from levels.json "xp", or {@code fallback}. */
    public double xp(String key, double fallback) {
        return xp.getOrDefault(key, fallback);
    }

    /** A power setting from levels.json "powers", or {@code fallback}. */
    public double power(String key, double fallback) {
        return powers.getOrDefault(key, fallback);
    }

    /** The recommended level for an enemy ring tier (1-5); 1 inside the safe lands. */
    public int ringLevel(int tier) {
        if (tier <= 0 || ringLevels.length == 0) return 1;
        return ringLevels[Math.min(tier, ringLevels.length) - 1];
    }

    /** The highest ring tier recommended for a level. */
    public int tierFor(int level) {
        int tier = 1;
        for (int t = 1; t <= ringLevels.length; t++) if (level >= ringLevels[t - 1]) tier = t;
        return tier;
    }

    /** The level that unlocks {@code power}, or -1 if none does. */
    public int powerLevel(String power) {
        for (Milestone m : milestones) if (m.power().equals(power)) return m.level();
        return -1;
    }

    public boolean hasPower(int level, String power) {
        int at = powerLevel(power);
        return at > 0 && level >= at;
    }

    @Nullable
    public Milestone milestone(int level) {
        for (Milestone m : milestones) if (m.level() == level) return m;
        return null;
    }

    /** The next milestone above {@code level}, or null past the last. */
    @Nullable
    public Milestone nextMilestone(int level) {
        Milestone best = null;
        for (Milestone m : milestones) if (m.level() > level && (best == null || m.level() < best.level())) best = m;
        return best;
    }

    public static LevelSettings fromJson(String id, JsonObject json) {
        JsonObject curve = json.has("xp_curve") ? json.getAsJsonObject("xp_curve") : new JsonObject();
        JsonObject stats = json.has("stats") ? json.getAsJsonObject("stats") : new JsonObject();
        Map<String, Double> xp = numbers(json, "xp");
        Map<String, Double> powers = numbers(json, "powers");
        int[] rings = DEFAULTS.ringLevels;
        if (json.has("ring_levels")) {
            var a = json.getAsJsonArray("ring_levels");
            rings = new int[a.size()];
            for (int i = 0; i < rings.length; i++) rings[i] = a.get(i).getAsInt();
        }
        List<Milestone> milestones = new ArrayList<>();
        if (json.has("milestones")) {
            for (JsonElement e : json.getAsJsonArray("milestones")) {
                JsonObject m = e.getAsJsonObject();
                String power = m.has("power") ? m.get("power").getAsString() : "";
                if (!power.isEmpty() && !POWERS.contains(power)) throw new IllegalArgumentException(id + ": unknown power " + power);
                milestones.add(new Milestone(m.get("level").getAsInt(), m.get("name").getAsString(),
                        m.has("desc") ? m.get("desc").getAsString() : "",
                        m.has("coins") ? m.get("coins").getAsInt() : 0,
                        m.has("weapon") ? m.get("weapon").getAsString() : "", power));
            }
        }
        milestones.sort(java.util.Comparator.comparingInt(Milestone::level));
        List<Rank> ranks = new ArrayList<>();
        if (json.has("ranks")) {
            for (JsonElement e : json.getAsJsonArray("ranks")) {
                JsonObject r = e.getAsJsonObject();
                String c = r.get("color").getAsString();
                if (!c.matches("#[0-9A-Fa-f]{6}")) throw new IllegalArgumentException(id + ": rank color must look like #A1B2C3, not " + c);
                ranks.add(new Rank(r.get("from").getAsInt(), r.get("name").getAsString(), Integer.parseInt(c.substring(1), 16)));
            }
            ranks.sort(java.util.Comparator.comparingInt(Rank::from));
        }
        if (ranks.isEmpty()) ranks.addAll(DEFAULT_RANKS);
        JsonObject post = json.has("past_cap") ? json.getAsJsonObject("past_cap") : new JsonObject();
        return new LevelSettings(
                curve.has("base") ? curve.get("base").getAsInt() : DEFAULTS.xpBase,
                curve.has("step") ? curve.get("step").getAsInt() : DEFAULTS.xpStep,
                curve.has("max") ? curve.get("max").getAsInt() : DEFAULTS.xpMax,
                curve.has("late_from") ? curve.get("late_from").getAsInt() : DEFAULTS.lateFrom,
                curve.has("late_step") ? curve.get("late_step").getAsInt() : DEFAULTS.lateStep,
                stats.has("cap_level") ? stats.get("cap_level").getAsInt() : DEFAULTS.statCap,
                stats.has("damage_per_level") ? stats.get("damage_per_level").getAsDouble() : DEFAULTS.damagePerLevel,
                stats.has("heart_every") ? stats.get("heart_every").getAsInt() : DEFAULTS.heartsEvery,
                stats.has("speed_per_level") ? stats.get("speed_per_level").getAsDouble() : DEFAULTS.speedPerLevel,
                xp, rings,
                post.has("every") ? Math.max(1, post.get("every").getAsInt()) : DEFAULTS.postCapEvery,
                post.has("coins") ? post.get("coins").getAsInt() : DEFAULTS.postCapCoins,
                List.copyOf(milestones), powers, List.copyOf(ranks));
    }

    private static Map<String, Double> numbers(JsonObject json, String key) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (!json.has(key)) return Map.of();
        for (var e : json.getAsJsonObject(key).entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) out.put(e.getKey(), e.getValue().getAsDouble());
        }
        return Map.copyOf(out);
    }
}
