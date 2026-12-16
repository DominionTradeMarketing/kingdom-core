package com.dominiontrademarketing.kingdomcore.rules;

/** Coin balance rules: never negative, spending fails if you can't afford it. */
public final class Wallet {
    private Wallet() {}

    public static long add(long balance, long amount) {
        if (amount < 0) throw new IllegalArgumentException("Use spend for negative amounts");
        long sum = balance + amount;
        return sum < balance ? Long.MAX_VALUE : sum;
    }

    /** @return the new balance, or -1 if the player can't afford it */
    public static long spend(long balance, long cost) {
        if (cost < 0) throw new IllegalArgumentException("cost must not be negative");
        return balance >= cost ? balance - cost : -1;
    }
}
