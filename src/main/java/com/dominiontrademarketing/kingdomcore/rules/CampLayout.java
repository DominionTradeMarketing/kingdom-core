package com.dominiontrademarketing.kingdomcore.rules;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * A raid war camp (data/kingdom_core/kingdom_camps/&lt;theme&gt;.json, made by tools/kingdom/make_camps.py).
 * Literal block grid; layer 0 is ground cover. The camp's front (+z) faces the kingdom.
 */
public record CampLayout(String theme, int sizeX, int sizeZ, ModuleDefinition.Shape shape) {

    public static CampLayout fromJson(String id, JsonObject json) {
        JsonArray size = json.getAsJsonArray("size");
        int sx = size.get(0).getAsInt();
        int sz = size.get(1).getAsInt();
        String theme = json.has("theme") ? json.get("theme").getAsString() : id;
        return new CampLayout(theme, sx, sz, ModuleDefinition.Shape.fromJson(json, sx, sz));
    }

    /**
     * The quarter turn (same steps as vanilla structure rotation: 1 = clockwise) that points the camp's front
     * at something dx, dz away from the camp.
     */
    public static int rotationToward(int dx, int dz) {
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? 3 : 1;
        return dz >= 0 ? 0 : 2;
    }

    /** World offset {x, z} from the camp's centre of grid cell x, z, turned rot quarter turns clockwise. */
    public int[] offset(int x, int z, int rot) {
        int lx = x - sizeX / 2;
        int lz = z - sizeZ / 2;
        return switch (rot & 3) {
            case 1 -> new int[] {-lz, lx};
            case 2 -> new int[] {-lx, -lz};
            case 3 -> new int[] {lz, -lx};
            default -> new int[] {lx, lz};
        };
    }
}
