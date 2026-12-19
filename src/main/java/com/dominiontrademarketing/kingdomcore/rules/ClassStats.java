package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * What each class is good and bad at, from kingdom_settings/class_stats.json. Always on while the player is that class
 * (skills/ClassStatHooks applies them). Every class must have a profile with a strength and a weakness:
 * {@link #problems} is what the boot check and the unit test run, so no class can be left out.
 */
public record ClassStats(Map<String, Profile> classes) {
    /** Most rows of strengths (and of weaknesses) the Class Master screen has room for. */
    public static final int MAX_ROWS = 4;
    /** Longest summary that fits on one line of that screen at the smallest window. */
    public static final int MAX_SUMMARY = 60;

    public static final ClassStats NONE = new ClassStats(Map.of());

    /** One stat. Positive is always good for the player. {@code min}/{@code max} keep a typo from breaking the game. */
    public enum Stat {
        HEALTH("health", -8, 12),
        DEFENSE("defense", -0.3, 0.3),
        MAGIC_RESIST("magic_resist", -0.5, 0.5),
        KNOCKBACK("knockback", 0, 1),
        HEALING("healing", -0.5, 0.5),
        MELEE("melee", -0.5, 0.5),
        RANGED("ranged", -0.5, 0.5),
        ATTACK_SPEED("attack_speed", -0.3, 0.3),
        COOLDOWN("cooldown", -0.3, 0.3),
        SPEED("speed", -0.2, 0.2),
        DODGE("dodge", -0.5, 0.5);

        public final String key;
        public final double min;
        public final double max;

        Stat(String key, double min, double max) {
            this.key = key;
            this.min = min;
            this.max = max;
        }

        static Stat byKey(String key) {
            for (Stat s : values()) if (s.key.equals(key)) return s;
            return null;
        }

        /** The line players read, like "+2 hearts" or "Skill cooldowns 10% shorter". */
        public String text(double v) {
            String sign = v > 0 ? "+" : "-";
            String pct = percent(Math.abs(v));
            return switch (this) {
                case HEALTH -> {
                    double hearts = Math.abs(v) / 2;
                    String n = hearts == Math.rint(hearts) ? String.valueOf((int) hearts) : String.valueOf(hearts);
                    yield sign + n + (hearts == 1 ? " heart" : " hearts");
                }
                case DEFENSE -> "Enemy hits hurt " + pct + (v > 0 ? " less" : " more");
                case MAGIC_RESIST -> "Fire and magic hurt " + pct + (v > 0 ? " less" : " more");
                case KNOCKBACK -> "Shrugs off " + pct + " of knockback";
                case HEALING -> sign + pct + " healing received";
                case MELEE -> sign + pct + " melee damage";
                case RANGED -> sign + pct + " bow damage";
                case ATTACK_SPEED -> sign + pct + " attack speed";
                case COOLDOWN -> "Skill cooldowns " + pct + (v > 0 ? " shorter" : " longer");
                case SPEED -> sign + pct + " movement speed";
                case DODGE -> "Dodge cooldown " + pct + (v > 0 ? " shorter" : " longer");
            };
        }

        private static String percent(double share) {
            double p = Math.round(share * 1000) / 10.0;
            return (p == Math.rint(p) ? String.valueOf((int) p) : String.valueOf(p)) + "%";
        }
    }

    /** One line on the class screen. {@code good} = a strength (green), else a weakness (red). */
    public record Line(String text, boolean good) {}

    /** One class's stats. A stat that isn't listed is 0 (no change). */
    public record Profile(String summary, Map<Stat, Double> values) {
        public static final Profile EMPTY = new Profile("", Map.of());

        public double get(Stat stat) {
            return values.getOrDefault(stat, 0.0);
        }

        /** Strengths first, then weaknesses, each in the order of {@link Stat}. */
        public List<Line> lines() {
            List<Line> out = new ArrayList<>(strengths());
            out.addAll(weaknesses());
            return out;
        }

        public List<Line> strengths() {
            return pick(true);
        }

        public List<Line> weaknesses() {
            return pick(false);
        }

        private List<Line> pick(boolean good) {
            List<Line> out = new ArrayList<>();
            for (Map.Entry<Stat, Double> e : values.entrySet()) {
                if (e.getValue() != 0 && (e.getValue() > 0) == good) out.add(new Line(e.getKey().text(e.getValue()), good));
            }
            return out;
        }
    }

    /** The profile of {@code classId}; {@link Profile#EMPTY} for no class or an unknown one. */
    public Profile of(String classId) {
        return classId == null ? Profile.EMPTY : classes.getOrDefault(classId, Profile.EMPTY);
    }

    /**
     * What's wrong for the classes in the game: a class with no entry, with no strength, with no weakness, or with more
     * rows than the screen shows. Empty when every class is covered.
     */
    public List<String> problems(Collection<String> classIds) {
        List<String> bad = new ArrayList<>();
        for (String id : classIds) {
            Profile p = classes.get(id);
            if (p == null) {
                bad.add(id + " has no stats in class_stats.json");
                continue;
            }
            int up = p.strengths().size(), down = p.weaknesses().size();
            if (up == 0) bad.add(id + " has no strength");
            if (down == 0) bad.add(id + " has no weakness");
            if (up > MAX_ROWS || down > MAX_ROWS) bad.add(id + " has more than " + MAX_ROWS + " strengths or weaknesses");
            if (p.summary().isEmpty()) bad.add(id + " has no summary line");
            if (p.summary().length() > MAX_SUMMARY) bad.add(id + " summary is longer than " + MAX_SUMMARY + " letters");
        }
        return bad;
    }

    public static ClassStats fromJson(JsonObject json) {
        Map<String, Profile> out = new LinkedHashMap<>();
        if (!json.has("classes")) throw new IllegalArgumentException("class_stats.json needs \"classes\"");
        for (Map.Entry<String, JsonElement> c : json.getAsJsonObject("classes").entrySet()) {
            JsonObject o = c.getValue().getAsJsonObject();
            Map<Stat, Double> values = new EnumMap<>(Stat.class);
            String summary = "";
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                String key = e.getKey().toLowerCase(Locale.ROOT);
                if (key.startsWith("_")) continue;
                if (key.equals("summary")) {
                    summary = e.getValue().getAsString();
                    continue;
                }
                Stat stat = Stat.byKey(key);
                if (stat == null) throw new IllegalArgumentException("class_stats.json: " + c.getKey() + " has an unknown stat '" + key + "'");
                double v = e.getValue().getAsDouble();
                if (v < stat.min || v > stat.max) {
                    throw new IllegalArgumentException("class_stats.json: " + c.getKey() + " " + key + " " + v + " is outside " + stat.min + " to " + stat.max);
                }
                if (v != 0) values.put(stat, v);
            }
            out.put(c.getKey(), new Profile(summary, Collections.unmodifiableMap(values)));
        }
        return new ClassStats(Collections.unmodifiableMap(out));
    }
}
