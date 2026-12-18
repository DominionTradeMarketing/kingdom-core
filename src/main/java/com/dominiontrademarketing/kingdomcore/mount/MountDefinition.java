package com.dominiontrademarketing.kingdomcore.mount;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;

/**
 * A mount loaded from data/kingdom_core/kingdom_mounts/&lt;id&gt;.json. All numbers are Draft.
 *
 * <ul>
 *   <li>{@code model}: which body it uses: a GeckoLib model in Mounts.GEO (mount_&lt;model&gt;), or "horse" for the vanilla horse.</li>
 *   <li>{@code source}: how you get it. "starter" (free from the Stablemaster), "stable" (claimed there, free unless
 *       {@code price} coins is set), or anything else (not sold; {@code how} tells players where it comes from).</li>
 *   <li>{@code health}, {@code speed} (horse speed attribute; a vanilla horse is 0.11 to 0.34),
 *       {@code jump} (jump strength at full charge; 0.7 is about 3 blocks, 0.85 about 4.5), {@code armor}.</li>
 *   <li>{@code step}: how high it walks up without jumping (1.0 = a full block, like a horse).</li>
 *   <li>{@code perks}: passive perks while ridden, see {@link MountPerks}.</li>
 *   <li>{@code requires_quest}: sold at the Stable only after this quest is done.</li>
 *   <li>{@code from_boss}: a rare boss id; everyone who helps defeat that boss gets this mount (first kill, guaranteed).</li>
 *   <li>{@code from_roost}: a Beast Roost theme; every member of a clan whose Roost of that theme is fully upgraded
 *       may ride this mount (lent by the clan: leaving the clan returns it).</li>
 *   <li>{@code flight_seconds}: if above 0 the mount flies. Holding jump climbs and uses wing stamina (this many
 *       seconds of climbing); out of stamina, or letting go, it glides down. Landing refills it.</li>
 *   <li>{@code coats}: coat id to texture. The first coat is the default.</li>
 * </ul>
 */
public record MountDefinition(
        String id,
        String name,
        int order,
        String model,
        String source,
        int price,
        String how,
        String about,
        String icon,
        double health,
        double speed,
        double jump,
        double armor,
        double step,
        java.util.List<String> perks,
        String requiresQuest,
        String fromBoss,
        String fromRoost,
        double flightSeconds,
        Map<String, Coat> coats) {

    public record Coat(String id, String name, String texture) {}

    public static final String STARTER = "starter";
    public static final String STABLE = "stable";

    public boolean starter() { return STARTER.equals(source); }
    public boolean soldAtStable() { return STABLE.equals(source); }
    /** It can fly: hold jump to climb while its wings last, let go to glide. */
    public boolean flies() { return flightSeconds > 0; }

    /** The default coat id (the first one in the file). */
    public String defaultCoat() {
        return coats.isEmpty() ? "" : coats.keySet().iterator().next();
    }

    /** The texture for {@code coatId}, or the default coat's if that coat doesn't exist. */
    public String texture(String coatId) {
        Coat c = coats.get(coatId);
        if (c == null) c = coats.get(defaultCoat());
        if (c != null) return c.texture();
        return "horse".equals(model) ? "minecraft:textures/entity/horse/horse_brown.png" : "kingdom_core:textures/entity/mount_" + model + ".png";
    }

    /** Blocks per second on flat ground, roughly (a horse's speed attribute times 43). For menus. */
    public int blocksPerSecond() {
        return (int) Math.round(speed * 43.17);
    }

    /** About how many blocks high it jumps, for menus. Vanilla's horse jump curve. */
    public double jumpBlocks() {
        double j = jump, h = 0, v = j;
        while (v > 0) {
            h += v;
            v = (v - 0.08) * 0.98;
        }
        return Math.round(h * 2) / 2.0;
    }

    public static MountDefinition fromJson(String id, JsonObject json) {
        Map<String, Coat> coats = new LinkedHashMap<>();
        if (json.has("coats")) {
            JsonObject c = json.getAsJsonObject("coats");
            for (String key : c.keySet()) {
                JsonObject o = c.getAsJsonObject(key);
                coats.put(key, new Coat(key, str(o, "name", key), str(o, "texture", "minecraft:textures/entity/horse/horse_brown.png")));
            }
        }
        return new MountDefinition(
                id,
                str(json, "name", id),
                json.has("order") ? json.get("order").getAsInt() : 100,
                str(json, "model", "horse"),
                str(json, "source", "hidden"),
                json.has("price") ? Math.max(0, json.get("price").getAsInt()) : 0,
                str(json, "how", ""),
                str(json, "about", ""),
                str(json, "icon", "minecraft:saddle"),
                num(json, "health", 30, 1, 200),
                num(json, "speed", 0.3, 0.05, 0.6),
                num(json, "jump", 0.7, 0.3, 1.5),
                num(json, "armor", 0, 0, 30),
                num(json, "step", 1.1, 0.6, 2.6),
                perks(json),
                str(json, "requires_quest", ""),
                str(json, "from_boss", ""),
                str(json, "from_roost", ""),
                num(json, "flight_seconds", 0, 0, 30),
                Collections.unmodifiableMap(coats));
    }

    private static java.util.List<String> perks(JsonObject json) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (json.has("perks")) json.getAsJsonArray("perks").forEach(e -> out.add(e.getAsString()));
        return java.util.List.copyOf(out);
    }

    public boolean hasPerk(String perk) {
        return perks.contains(perk);
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static double num(JsonObject o, String key, double fallback, double min, double max) {
        double v = o.has(key) ? o.get(key).getAsDouble() : fallback;
        return Math.max(min, Math.min(max, v));
    }
}
