package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonObject;

/**
 * The town bank, from data/kingdom_core/kingdom_settings/bank.json (all Draft numbers). Coins a player carries can be
 * lost on death; banked coins are always safe and earn a little interest each day. Plain Java so the sums can be unit
 * tested.
 *
 * @param deathLossPercent  share of carried coins lost on death, in percent
 * @param deathLossMax      most coins one death can take
 * @param safeBelowLevel    players below this level lose nothing
 * @param interestPercent   interest a day on banked coins, in percent
 * @param interestMax       most interest one day can pay
 * @param catchUpDays       most missed days paid on login
 * @param quickAmounts      the deposit, withdraw and send buttons at the Banker
 * @param pocketDefault     pocket money: walking into town or your own kingdom banks carried coins above this
 * @param pocketChoices     the pocket money a player can pick at the Banker ({@link #KEEP_ALL} turns auto-banking off)
 */
public record BankSettings(double deathLossPercent, long deathLossMax, int safeBelowLevel, double interestPercent,
                           long interestMax, int catchUpDays, long[] quickAmounts, long pocketDefault, long[] pocketChoices) {

    /** Pocket money setting that keeps every carried coin (no auto-banking). */
    public static final long KEEP_ALL = Long.MAX_VALUE;

    public static final BankSettings DEFAULTS = new BankSettings(10, 150, 5, 1, 50, 7, new long[] {10, 50, 100, 500},
            100, new long[] {0, 50, 100, 250, 500});

    public static BankSettings fromJson(String id, JsonObject json) {
        long[] quick = DEFAULTS.quickAmounts;
        if (json.has("quick_amounts")) {
            var a = json.getAsJsonArray("quick_amounts");
            long[] q = new long[a.size()];
            int n = 0;
            for (int i = 0; i < a.size(); i++) {
                long v = a.get(i).getAsLong();
                if (v > 0) q[n++] = v;
            }
            if (n > 0) quick = java.util.Arrays.copyOf(q, n);
        }
        long[] pockets = DEFAULTS.pocketChoices;
        if (json.has("pocket_choices")) {
            var a = json.getAsJsonArray("pocket_choices");
            long[] q = new long[a.size()];
            int n = 0;
            for (int i = 0; i < a.size(); i++) {
                long v = a.get(i).getAsLong();
                if (v >= 0) q[n++] = v;
            }
            if (n > 0) pockets = java.util.Arrays.copyOf(q, n);
        }
        return new BankSettings(
                json.has("death_loss_percent") ? clamp(json.get("death_loss_percent").getAsDouble(), 0, 100) : DEFAULTS.deathLossPercent,
                json.has("death_loss_max") ? Math.max(0, json.get("death_loss_max").getAsLong()) : DEFAULTS.deathLossMax,
                json.has("safe_below_level") ? Math.max(0, json.get("safe_below_level").getAsInt()) : DEFAULTS.safeBelowLevel,
                json.has("interest_percent_per_day") ? clamp(json.get("interest_percent_per_day").getAsDouble(), 0, 100) : DEFAULTS.interestPercent,
                json.has("interest_max_per_day") ? Math.max(0, json.get("interest_max_per_day").getAsLong()) : DEFAULTS.interestMax,
                json.has("catch_up_days") ? Math.max(1, json.get("catch_up_days").getAsInt()) : DEFAULTS.catchUpDays,
                quick,
                json.has("pocket_default") ? Math.max(0, json.get("pocket_default").getAsLong()) : DEFAULTS.pocketDefault,
                pockets);
    }

    /** The pocket money a player keeps: their own pick, or the default when they never picked ({@code chosen} < 0). */
    public long pocket(long chosen) {
        return chosen < 0 ? pocketDefault : chosen;
    }

    /** Coins to bank automatically when someone carrying {@code carried} keeps {@code pocket}. */
    public static long autoDeposit(long carried, long pocket) {
        if (pocket == KEEP_ALL || carried <= pocket) return 0;
        return carried - Math.max(0, pocket);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Coins lost on death when carrying {@code carried} at {@code level}. Rounded down, so 9 coins at 10% lose none. */
    public long deathLoss(long carried, int level) {
        if (carried <= 0 || level < safeBelowLevel) return 0;
        long loss = (long) Math.floor(carried * deathLossPercent / 100.0);
        return Math.max(0, Math.min(Math.min(loss, deathLossMax), carried));
    }

    /** Interest for one day on {@code banked} coins: rounded down, at most {@code interestMax}. */
    public long dailyInterest(long banked) {
        if (banked <= 0) return 0;
        long i = (long) Math.floor(banked * interestPercent / 100.0);
        return Math.max(0, Math.min(i, interestMax));
    }

    /**
     * Interest for the days from {@code lastPaidDay} (already paid) to {@code today}, paying at most catchUpDays of them,
     * each day on the balance including the days before. A first visit ({@code lastPaidDay} < 0) pays nothing.
     */
    public long interestSince(long banked, long lastPaidDay, long today) {
        if (lastPaidDay < 0 || today <= lastPaidDay) return 0;
        long days = Math.min(today - lastPaidDay, catchUpDays);
        long total = 0;
        long balance = banked;
        for (long d = 0; d < days; d++) {
            long i = dailyInterest(balance);
            total += i;
            balance += i;
        }
        return total;
    }
}
