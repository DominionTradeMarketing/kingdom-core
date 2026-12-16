package com.dominiontrademarketing.kingdomcore.rules;

/** Roman numerals for building levels (I, II, III). */
public final class KingdomRomans {
    private KingdomRomans() {}

    public static String of(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> Integer.toString(n);
        };
    }
}
