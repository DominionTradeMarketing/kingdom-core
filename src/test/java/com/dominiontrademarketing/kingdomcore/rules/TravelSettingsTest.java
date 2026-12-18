package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class TravelSettingsTest {
    private final TravelSettings s = TravelSettings.DEFAULTS;

    @Test
    void townIsFreeAndOtherTripsCostMoreWithDistance() {
        assertEquals(0, s.cost(2400, true));
        assertEquals(5, s.cost(0, false));
        assertEquals(5, s.cost(499, false));
        assertEquals(7, s.cost(500, false));
        assertEquals(15, s.cost(2600, false));
        assertTrue(s.cost(-10, false) >= 0);
    }

    @Test
    void readsTheDataFileAndKeepsDefaultsForMissingKeys() {
        TravelSettings t = TravelSettings.fromJson("travel", JsonParser.parseString(
                "{\"base_cost\": 10, \"town_free\": false, \"warmup_seconds\": -3}").getAsJsonObject());
        assertEquals(10, t.baseCost());
        assertFalse(t.townFree());
        assertEquals(0, t.warmupSeconds());
        assertEquals(TravelSettings.DEFAULTS.cooldownSeconds(), t.cooldownSeconds());
        assertEquals(10, t.cost(100, true));
        assertEquals(TravelSettings.DEFAULTS.tpaCooldownSeconds(), t.tpaCooldownSeconds());
        t = TravelSettings.fromJson("travel", JsonParser.parseString(
                "{\"tpa_warmup_seconds\": 5, \"tpa_cooldown_seconds\": -1, \"tpa_expire_seconds\": 2}").getAsJsonObject());
        assertEquals(5, t.tpaWarmupSeconds());
        assertEquals(0, t.tpaCooldownSeconds());
        assertEquals(10, t.tpaExpireSeconds());
    }

    @Test
    void readsPlainTeleportToAPlayer() {
        assertEquals("H0rizin", TravelSettings.parsePlayerTeleport("/tp H0rizin"));
        assertEquals("Some_Friend", TravelSettings.parsePlayerTeleport("minecraft:teleport Some_Friend "));
        assertNull(TravelSettings.parsePlayerTeleport("/tp @s 1 2 3"));
        assertNull(TravelSettings.parsePlayerTeleport("/tp @p"));
        assertNull(TravelSettings.parsePlayerTeleport("/tp Alice Bob"));
        assertNull(TravelSettings.parsePlayerTeleport("/tp 100"));
        assertNull(TravelSettings.parsePlayerTeleport("/tpa Alice"));
    }

    @Test
    void readsXaerosTeleportCommands() {
        var c = TravelSettings.parseTeleport("tp @s -1232 83 -1006", 0, 0);
        assertNotNull(c);
        assertEquals(-1232, c.x());
        assertEquals(-1006, c.z());
        c = TravelSettings.parseTeleport("/tp @s 100 ~ 200", 0, 0);
        assertNotNull(c);
        assertEquals(100, c.x());
        assertEquals(200, c.z());
        c = TravelSettings.parseTeleport("minecraft:teleport 10.5 64 -20.5", 0, 0);
        assertNotNull(c);
        assertEquals(10.5, c.x());
        assertEquals(-20.5, c.z());
        c = TravelSettings.parseTeleport("tp H0rizin ~10 ~ ~-5", 100, 100);
        assertNotNull(c);
        assertEquals(110, c.x());
        assertEquals(95, c.z());
    }

    @Test
    void ignoresOtherCommands() {
        assertNull(TravelSettings.parseTeleport("tp @s SomeoneElse", 0, 0));
        assertNull(TravelSettings.parseTeleport("tp @s 1 2 3 facing 4 5 6", 0, 0));
        assertNull(TravelSettings.parseTeleport("kingdom travel", 0, 0));
        assertNull(TravelSettings.parseTeleport("tpa 1 2 3", 0, 0));
        assertNull(TravelSettings.parseTeleport("tp @s ^ ^ ^5", 0, 0));
    }
}
