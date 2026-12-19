package com.dominiontrademarketing.kingdomcore.rules;

/** The "60 / 60" number inside a health bar. No Minecraft code. */
public final class HealthText {
    private HealthText() {}

    /**
     * Health over max health as whole numbers. The first number never reads higher than the second (play test
     * 2026-12-18: a companion showed "61 / 60" when its max health wasn't a whole number), and anyone alive shows
     * at least 1.
     */
    public static String of(double hp, double max) {
        int top = Math.max(1, (int) Math.round(max));
        int now = hp <= 0 ? 0 : Math.max(1, Math.min(top, (int) Math.ceil(hp)));
        return now + " / " + top;
    }

    /** How full the bar is, 0 to 1. */
    public static float fill(double hp, double max) {
        return (float) Math.min(1, Math.max(0, hp / Math.max(1, max)));
    }
}
