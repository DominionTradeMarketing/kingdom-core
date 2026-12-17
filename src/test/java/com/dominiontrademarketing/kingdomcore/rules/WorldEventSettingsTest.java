package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class WorldEventSettingsTest {
    private static WorldEventSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/world_events.json");
        return WorldEventSettings.fromJson("world_events", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test
    void shippedFileParses() throws Exception {
        WorldEventSettings s = shipped();
        assertEquals(3, s.events().size());
        assertEquals(40, s.reward(1));
        assertEquals(40 + 15 * 3, s.reward(4));
        assertNotNull(s.kind("fallen_star"));
    }

    @Test
    void everyEventHasEnemiesAndAnEliteFromItsFirstTier() throws Exception {
        for (WorldEventSettings.Kind k : shipped().events()) {
            for (int tier = k.minTier(); tier <= 5; tier++) {
                assertFalse(k.mobsAt(tier).isEmpty(), k.id() + " tier " + tier);
                assertNotNull(k.eliteAt(tier), k.id() + " tier " + tier);
            }
        }
    }

    @Test
    void nightOnlyEventsWaitForNight() throws Exception {
        WorldEventSettings s = shipped();
        WorldEventSettings.Kind dead = s.kind("restless_dead");
        assertFalse(dead.allowed(3, false));
        assertTrue(dead.allowed(3, true));
        assertFalse(dead.allowed(1, true), "below its first tier");
        Random r = new Random(1);
        for (int i = 0; i < 200; i++) assertNotEquals("restless_dead", s.pick(r, 3, false).id());
    }

    @Test
    void elitesGetStrongerFurtherOut() throws Exception {
        WorldEventSettings.Kind star = shipped().kind("fallen_star");
        assertEquals("kingdom_core:thorn_boar", star.eliteAt(1).id());
        assertEquals("kingdom_core:crystal_golem", star.eliteAt(4).id());
        assertNull(star.eliteAt(0));
    }

    @Test
    void wavesGrowWithPlayers() throws Exception {
        WorldEventSettings.Kind k = shipped().kind("bandit_ambush");
        assertEquals(3, k.waveSize(1));
        assertEquals(7, k.waveSize(3));
        assertEquals(3, k.waveSize(0));
    }

    @Test
    void delaysStayInsideTheJitter() throws Exception {
        WorldEventSettings s = shipped();
        Random r = new Random(5);
        for (int i = 0; i < 500; i++) {
            long m = s.nextDelayMs(r) / 60_000L;
            assertTrue(m >= 30 && m <= 50, "delay " + m);
        }
    }

    private static void assertNotEquals(String a, String b) {
        assertFalse(a.equals(b), a + " picked");
    }
}
