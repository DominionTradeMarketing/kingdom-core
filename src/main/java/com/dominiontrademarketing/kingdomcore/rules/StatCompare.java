package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

/**
 * Gear stat lines and "is this better than what I use?" (person 2026-12-19: a boss bow showed no numbers, so there
 * was no way to tell if it beat the bow in hand). References: Diablo 4 and Borderlands put a green up or red down
 * arrow with the change next to every stat, against the item you'd replace; WoW, Diablo and PoE add one plain verdict
 * so nobody has to add up stats; Diablo 4 players complained that per-stat arrows alone mislead, so the verdict follows
 * one main number per kind (damage per second for weapons, a defense score for armor). Plain Java so it can be unit
 * tested; the item side lives in {@code gear.ItemStats}. Thresholds are Draft.
 */
public final class StatCompare {
    /** A main number within this share of the other item's counts as "about the same". Draft. */
    public static final double SAME_SHARE = 0.03;

    public enum Unit { NUMBER, PERCENT, SECONDS, BLOCKS }

    public enum Verdict { UPGRADE, DOWNGRADE, SAME, NOTHING_TO_COMPARE }

    /**
     * One stat. {@code value} is what's compared (for a damage range, its average); {@code text} is shown instead of
     * the formatted value when not empty ("6-10"). {@code main} marks the number the verdict follows.
     */
    public record Stat(String key, String label, double value, Unit unit, boolean higherBetter, boolean main, String text) {
        public Stat(String key, String label, double value, Unit unit) {
            this(key, label, value, unit, true, false, "");
        }

        public Stat asMain() {
            return new Stat(key, label, value, unit, higherBetter, true, text);
        }

        public Stat lowerBetter() {
            return new Stat(key, label, value, unit, false, main, text);
        }

        public Stat withText(String t) {
            return new Stat(key, label, value, unit, higherBetter, main, t);
        }

        public String shown() {
            return text.isEmpty() ? format(value, unit) : text;
        }
    }

    /** A stat with its change against the other item: NaN when there is nothing to compare. */
    public record Line(Stat stat, double change) {
        public boolean better() {
            return !Double.isNaN(change) && Math.abs(change) >= 0.005 && (change > 0) == stat.higherBetter();
        }

        public boolean worse() {
            return !Double.isNaN(change) && Math.abs(change) >= 0.005 && (change > 0) != stat.higherBetter();
        }
    }

    /** Every line (this item's stats, then stats only the other item has, at 0) and the verdict on the main number. */
    public record Result(List<Line> lines, Verdict verdict, double mainShare, String mainLabel) {}

    private StatCompare() {}

    /** Compares {@code mine} against {@code other} (null: nothing to compare against). */
    public static Result compare(List<Stat> mine, @Nullable List<Stat> other) {
        Map<String, Stat> theirs = new LinkedHashMap<>();
        if (other != null) for (Stat s : other) theirs.put(s.key(), s);
        List<Line> lines = new ArrayList<>();
        for (Stat s : mine) {
            Stat o = theirs.get(s.key());
            double change = other == null ? Double.NaN : s.value() - (o == null ? 0 : o.value());
            lines.add(new Line(s, change));
        }
        if (other != null) {
            java.util.Set<String> have = new java.util.HashSet<>();
            for (Stat s : mine) have.add(s.key());
            for (Stat o : other) {
                if (have.contains(o.key()) || o.value() == 0) continue;
                lines.add(new Line(new Stat(o.key(), o.label(), 0, o.unit(), o.higherBetter(), false, ""), -o.value()));
            }
        }
        Stat main = null;
        for (Stat s : mine) if (s.main()) main = s;
        if (other == null || main == null) return new Result(lines, Verdict.NOTHING_TO_COMPARE, 0, main == null ? "" : main.label());
        Stat o = theirs.get(main.key());
        double ov = o == null ? 0 : o.value();
        double share;
        if (ov <= 0) share = main.value() > 0 ? 1 : 0;
        else share = (main.value() - ov) / ov;
        if (!main.higherBetter()) share = -share;
        Verdict v = share >= SAME_SHARE ? Verdict.UPGRADE : share <= -SAME_SHARE ? Verdict.DOWNGRADE : Verdict.SAME;
        return new Result(lines, v, share, main.label());
    }

    // ------------------------------------------------------------ text

    /** "7.5", "12%", "0.5s", "3.5 blocks" */
    public static String format(double v, Unit unit) {
        String n = number(unit == Unit.PERCENT ? v * 100 : v);
        return switch (unit) {
            case PERCENT -> n + "%";
            case SECONDS -> n + "s";
            case BLOCKS -> n + " blocks";
            case NUMBER -> n;
        };
    }

    /** "+1.5", "-2", "+12%"; "" when the change rounds to nothing. */
    public static String delta(double change, Unit unit) {
        if (Double.isNaN(change)) return "";
        double shown = unit == Unit.PERCENT ? change * 100 : change;
        if (Math.abs(shown) < 0.05) return "";
        String n = number(Math.abs(shown));
        return (change > 0 ? "+" : "-") + n + (unit == Unit.PERCENT ? "%" : unit == Unit.SECONDS ? "s" : "");
    }

    /** "▲ +1.5" for a better line, "▼ -2" for a worse one, "" when equal or nothing to compare. */
    public static String arrow(Line l) {
        String d = delta(l.change(), l.stat().unit());
        if (d.isEmpty()) return "";
        return (l.better() ? "\u25B2 " : "\u25BC ") + d;
    }

    /** One line for the top of the tooltip, like "▲ Upgrade: +22% damage per second vs your Greenwood Longbow". */
    public static String verdictText(Result r, String otherName) {
        String pct = Math.round(Math.abs(r.mainShare()) * 100) + "%";
        String what = r.mainLabel().toLowerCase(Locale.ROOT);
        return switch (r.verdict()) {
            case UPGRADE -> "\u25B2 Upgrade: +" + pct + " " + what + " vs your " + otherName;
            case DOWNGRADE -> "\u25BC Weaker: -" + pct + " " + what + " vs your " + otherName;
            case SAME -> "\u25A0 About the same " + what + " as your " + otherName;
            case NOTHING_TO_COMPARE -> "";
        };
    }

    /** Whole numbers stay whole; others get one decimal ("7", "7.5", "0.8"). */
    public static String number(double v) {
        double r = Math.round(v * 10) / 10.0;
        if (Math.abs(r - Math.rint(r)) < 1e-9) return Long.toString(Math.round(r));
        return String.format(Locale.ROOT, "%.1f", r);
    }
}
