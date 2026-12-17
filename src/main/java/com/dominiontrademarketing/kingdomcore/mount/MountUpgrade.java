package com.dominiontrademarketing.kingdomcore.mount;

import java.util.List;

/** Stable upgrades: bought from the Stablemaster in ranks, and they count for every mount the player owns. */
public enum MountUpgrade {
    HORSESHOES("horseshoes", "Horseshoes", "minecraft:iron_boots"),
    BARDING("barding", "Barding", "minecraft:iron_horse_armor"),
    SADDLEBAGS("saddlebags", "Saddlebags", "minecraft:chest");

    private final String id;
    private final String title;
    private final String icon;

    MountUpgrade(String id, String title, String icon) {
        this.id = id;
        this.title = title;
        this.icon = icon;
    }

    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    public String icon() {
        return icon;
    }

    public static MountUpgrade byId(String id) {
        for (MountUpgrade u : values()) if (u.id.equals(id)) return u;
        return null;
    }

    /** Coins for each rank (rank 1 first), from mounts.json. */
    public List<Integer> costs(MountSettings s) {
        return switch (this) {
            case HORSESHOES -> s.horseshoeCosts();
            case BARDING -> s.bardingCosts();
            case SADDLEBAGS -> s.saddlebagCosts();
        };
    }

    public int maxRank(MountSettings s) {
        return costs(s).size();
    }

    /** What a rank gives, like "+10% speed", "4 armor" or "18 slots". */
    public String effect(MountSettings s, int rank) {
        return switch (this) {
            case HORSESHOES -> "+" + Math.round(rank * s.horseshoeSpeed() * 100) + "% speed";
            case BARDING -> "+" + fmt(rank * s.bardingArmor()) + " armor";
            case SADDLEBAGS -> rank * 9 + " bag slots";
        };
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? Integer.toString((int) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }
}
