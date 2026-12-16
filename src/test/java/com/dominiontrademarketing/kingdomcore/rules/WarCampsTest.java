package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class WarCampsTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core/kingdom_camps");
    private static final List<String> THEMES = List.of("stone", "dread", "sylvan", "dwarven", "arcane");
    /** Ground cover that spreads or falls would leave the land changed after the camp packs away. */
    private static final Set<String> NEVER = Set.of("minecraft:grass_block", "minecraft:mycelium", "minecraft:sand",
            "minecraft:red_sand", "minecraft:gravel", "minecraft:tnt", "minecraft:fire", "minecraft:lava", "minecraft:water");

    private static CampLayout read(String theme) throws Exception {
        try (Reader r = Files.newBufferedReader(DATA.resolve(theme + ".json"))) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            return CampLayout.fromJson(theme, o);
        }
    }

    @Test
    void everyThemeHasACampMadeOfSafeBlocks() throws Exception {
        for (String theme : THEMES) {
            CampLayout c = read(theme);
            assertEquals(theme, c.theme());
            assertTrue(c.shape().count() > 120, theme + " camp is too small");
            Set<String> ground = new HashSet<>();
            c.shape().forEach((x, y, z, token) -> {
                assertTrue(token.startsWith("minecraft:"), theme + " uses a role token " + token);
                String block = token.contains("[") ? token.substring(0, token.indexOf('[')) : token;
                assertFalse(NEVER.contains(block), theme + " camp uses " + block);
                assertFalse(block.contains("chest") || block.contains("shulker"), theme + " camp has a container players could lose things in: " + block);
                if (y == 0) ground.add(block);
            });
            assertFalse(ground.isEmpty(), theme + " has no ground cover");
            assertTrue(c.shape().height() >= 4, theme + " camp has no tents");
        }
    }

    @Test
    void campFacesTheKingdom() {
        // front is +z: a kingdom to the south needs no turn, to the west one clockwise turn, and so on
        assertEquals(0, CampLayout.rotationToward(0, 30));
        assertEquals(2, CampLayout.rotationToward(3, -30));
        assertEquals(1, CampLayout.rotationToward(-30, 4));
        assertEquals(3, CampLayout.rotationToward(30, -4));
        CampLayout c = new CampLayout("x", 21, 13, null);
        // the front-middle cell ends up on the kingdom's side whichever way it turns
        int[] south = c.offset(10, 12, 0);
        assertArrayEquals(new int[] {0, 6}, south);
        assertArrayEquals(new int[] {-6, 0}, c.offset(10, 12, 1));
        assertArrayEquals(new int[] {0, -6}, c.offset(10, 12, 2));
        assertArrayEquals(new int[] {6, 0}, c.offset(10, 12, 3));
    }
}
