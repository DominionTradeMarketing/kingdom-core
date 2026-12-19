package com.dominiontrademarketing.kingdomcore.rules;

/**
 * The four named layers under the overworld, like Terraria's underground and cavern layers: each has its own name,
 * look, enemies and gems, and the two deepest are one enemy tier harder than the land above them (person, card
 * 2026-12-18 06:12 UTC: "Yes, gently (+1 tier deep)"), so going down is the risk-for-better-loot choice. Under town
 * (ring 0) stays safe. By absolute height, so the same depth reads the same everywhere (Draft heights). Plain Java
 * so it can be unit tested.
 */
public final class DepthLayers {
    /**
     * A layer: everything at or below {@code top} down to the next layer's top. {@code tierBonus} is added to the
     * distance ring's tier (never above 5, never in town).
     */
    public enum Layer {
        SURFACE("surface", "The surface", Integer.MAX_VALUE, 0, ""),
        SHALLOWS("shallows", "The Shallows", Integer.MAX_VALUE, 0, "Tunnels near the surface: goblins and spiders"),
        HOLLOWS("hollows", "The Hollows", 40, 0, "Wide caves: gloom slimes, cave spiders, gems by biome"),
        DEEPROCK("deeprock", "The Deeprock", 0, 1, "Deepslate: Duskblades and Deepsteel. One tier harder"),
        ABYSS("abyss", "The Abyss", -32, 1, "The deepest dark: crystal golems, rare gems. One tier harder");

        public final String id, title, blurb;
        /** Highest block Y (inclusive) of the layer. */
        public final int top;
        public final int tierBonus;

        Layer(String id, String title, int top, int tierBonus, String blurb) {
            this.id = id;
            this.title = title;
            this.top = top;
            this.tierBonus = tierBonus;
            this.blurb = blurb;
        }

        public boolean deep() {
            return tierBonus > 0;
        }
    }

    /** How far under the surface (the top of the ground in this column) counts as underground. */
    public static final int UNDER = 6;

    private DepthLayers() {}

    /** The layer at height {@code y} for someone {@code underground}; on the surface it's always SURFACE. */
    public static Layer at(int y, boolean underground) {
        if (!underground) return Layer.SURFACE;
        if (y <= Layer.ABYSS.top) return Layer.ABYSS;
        if (y <= Layer.DEEPROCK.top) return Layer.DEEPROCK;
        if (y <= Layer.HOLLOWS.top) return Layer.HOLLOWS;
        return Layer.SHALLOWS;
    }

    /** Whether a spot {@code y} with ground top {@code surface} (and {@code sky} if it sees the sky) is underground. */
    public static boolean underground(int y, int surface, boolean sky) {
        return !sky && y < surface - UNDER;
    }

    /** The enemy tier here: the ring's tier plus the layer's bonus, at most 5; the safe ring around town stays 0. */
    public static int tier(int ringTier, Layer layer) {
        if (ringTier <= 0) return 0;
        return Math.min(5, ringTier + layer.tierBonus);
    }

    /** Unit checks for the boot self test: an empty string when all pass, else what failed. */
    public static String selfTest() {
        StringBuilder bad = new StringBuilder();
        if (at(200, false) != Layer.SURFACE) bad.append("surface; ");
        if (at(90, true) != Layer.SHALLOWS) bad.append("y90 shallows; ");
        if (at(40, true) != Layer.HOLLOWS || at(41, true) != Layer.SHALLOWS) bad.append("hollows top 40; ");
        if (at(0, true) != Layer.DEEPROCK || at(1, true) != Layer.HOLLOWS) bad.append("deeprock top 0; ");
        if (at(-32, true) != Layer.ABYSS || at(-31, true) != Layer.DEEPROCK) bad.append("abyss top -32; ");
        if (tier(0, Layer.ABYSS) != 0) bad.append("town stays safe; ");
        if (tier(2, Layer.HOLLOWS) != 2 || tier(2, Layer.DEEPROCK) != 3 || tier(5, Layer.ABYSS) != 5) bad.append("tier bonus; ");
        if (underground(70, 72, false) || !underground(60, 72, false) || underground(10, 72, true)) bad.append("underground test; ");
        return bad.toString();
    }
}
