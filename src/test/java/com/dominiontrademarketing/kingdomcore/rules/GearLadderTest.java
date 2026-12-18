package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class GearLadderTest {
    private static JsonObject file() throws IOException {
        return JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/data/kingdom_core/kingdom_settings/gear_tiers.json"))).getAsJsonObject();
    }

    private static final List<String> BOSSES = List.of("naga", "lich", "minoshroom", "hydra", "knight_phantom", "ur_ghast", "alpha_yeti", "snow_queen");

    @Test
    void shippedLadderHasTenTiersEachBossOpeningOne() throws IOException {
        GearLadder l = GearLadder.fromJson(file());
        assertEquals(10, l.top());
        int boss = 0;
        for (GearLadder.Tier t : l.tiers()) {
            if (t.boss().isEmpty()) continue;
            assertEquals(BOSSES.get(boss++), t.boss(), "tier " + t.tier() + " boss order");
            assertFalse(t.bossName().isEmpty());
            assertFalse(t.part().isEmpty());
        }
        assertEquals(BOSSES.size(), boss, "every gate boss opens a tier");
        assertTrue(l.tier(10).level() <= 50, "tier 10 must be reachable before the level cap");
    }

    /** The owner's "not overpowered after an hour" rule: a fresh player (about level 8, no bosses) stays on tiers 1-2. */
    @Test
    void firstHourStaysLow() throws IOException {
        GearLadder l = GearLadder.fromJson(file());
        assertEquals(1, l.allowed(1, Set.of()));
        assertEquals(2, l.allowed(8, Set.of()));
        assertEquals(2, l.allowed(50, Set.of()), "levels alone never skip the bosses");
        assertEquals(2, l.allowed(8, Set.of("naga")), "the Naga alone doesn't skip the level");
        assertEquals(3, l.allowed(10, Set.of("naga")));
        assertEquals(10, l.allowed(50, Set.copyOf(BOSSES)));
        assertEquals(3, l.allowed(50, Set.of("naga", "minoshroom")), "a boss out of order doesn't skip the Lich");
    }

    @Test
    void lockSaysTheVeryNextStep() throws IOException {
        GearLadder l = GearLadder.fromJson(file());
        assertNull(l.lock(2, 5, Set.of()));
        assertEquals("needs Lv 10 and the Naga beaten", l.lock(3, 5, Set.of()));
        assertEquals("needs the Naga beaten", l.lock(3, 12, Set.of()));
        assertEquals("needs Lv 10", l.lock(3, 9, Set.of("naga")));
        assertTrue(l.lock(6, 30, Set.of("naga")).startsWith("needs tier 4 first"), l.lock(6, 30, Set.of("naga")));
    }

    @Test
    void miningSetFollowsMiningRank() throws IOException {
        GearLadder l = GearLadder.fromJson(file());
        for (String piece : l.items().keySet()) {
            assertEquals("delver", l.itemRank(piece), piece + " should open with a mining rank, not a boss");
        }
        assertEquals("", l.itemRank("kingdom_core:naga_steel_warrior_helmet"));
    }

    @Test
    void rejectsBadTables() throws IOException {
        JsonObject skip = file();
        skip.getAsJsonArray("tiers").remove(1);
        assertThrows(IllegalArgumentException.class, () -> GearLadder.fromJson(skip));
        JsonObject lower = file();
        lower.getAsJsonArray("tiers").get(4).getAsJsonObject().addProperty("level", 1);
        assertThrows(IllegalArgumentException.class, () -> GearLadder.fromJson(lower));
        JsonObject gated = file();
        gated.getAsJsonArray("tiers").get(0).getAsJsonObject().addProperty("boss", "naga");
        assertThrows(IllegalArgumentException.class, () -> GearLadder.fromJson(gated));
    }
}
