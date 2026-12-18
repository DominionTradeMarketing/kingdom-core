package com.dominiontrademarketing.kingdomcore.rules;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Paying for kingdom work from the clan bank and the clan's stock of materials (plus what the builder carries).
 * Plain Java so it can be unit tested.
 */
public final class KingdomCosts {
    private KingdomCosts() {}

    /**
     * How a coin price is split: the clan bank pays first, the builder's own coins cover the rest.
     * Returns {fromBank, fromBuilder}, or null when both together still fall short.
     */
    public static long[] splitCoins(long price, long bank, long builder) {
        long fromBank = Math.min(Math.max(0, bank), Math.max(0, price));
        long rest = Math.max(0, price) - fromBank;
        if (rest > Math.max(0, builder)) return null;
        return new long[] {fromBank, rest};
    }

    /** What is still missing: material id to how many more are needed. Empty when the stock covers it. */
    public static Map<String, Integer> missing(Map<String, Integer> need, Map<String, Integer> stock, Map<String, Integer> carried) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : need.entrySet()) {
            int have = stock.getOrDefault(e.getKey(), 0) + carried.getOrDefault(e.getKey(), 0);
            if (have < e.getValue()) out.put(e.getKey(), e.getValue() - have);
        }
        return out;
    }

    /**
     * Takes {@code need} from the stock first, then from what the builder carries.
     * Returns how many of each item to take from the builder's inventory. Changes {@code stock}.
     * Call only when {@link #missing} is empty.
     */
    public static Map<String, Integer> take(Map<String, Integer> need, Map<String, Integer> stock) {
        Map<String, Integer> fromPlayer = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : need.entrySet()) {
            int left = e.getValue();
            int inStock = stock.getOrDefault(e.getKey(), 0);
            int used = Math.min(inStock, left);
            if (used > 0) {
                if (inStock - used == 0) stock.remove(e.getKey());
                else stock.put(e.getKey(), inStock - used);
            }
            left -= used;
            if (left > 0) fromPlayer.put(e.getKey(), left);
        }
        return fromPlayer;
    }

    /** Adds materials back to the stock, scaled by {@code share} (rounded down). */
    public static void refund(Map<String, Integer> paid, Map<String, Integer> stock, double share) {
        for (Map.Entry<String, Integer> e : paid.entrySet()) {
            int back = (int) Math.floor(e.getValue() * share);
            if (back > 0) stock.merge(e.getKey(), back, Integer::sum);
        }
    }

    /** {@code a} scaled by {@code share}, rounded up, for re-theme prices. */
    public static Map<String, Integer> scale(Map<String, Integer> a, double share) {
        Map<String, Integer> out = new LinkedHashMap<>();
        a.forEach((k, v) -> {
            int n = (int) Math.ceil(v * share);
            if (n > 0) out.put(k, n);
        });
        return out;
    }
}
