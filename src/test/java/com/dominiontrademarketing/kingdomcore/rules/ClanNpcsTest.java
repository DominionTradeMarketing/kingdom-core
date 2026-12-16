package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

/** Clan NPC hiring, wages, expeditions and companion training numbers. */
class ClanNpcsTest {
    private static final Path DATA = Path.of("src/main/resources/data/kingdom_core");

    private static ClanNpcSettings settings() throws IOException {
        try (Reader r = new InputStreamReader(Files.newInputStream(DATA.resolve("kingdom_settings/clan_npcs.json")), StandardCharsets.UTF_8)) {
            return ClanNpcSettings.fromJson("clan_npcs", JsonParser.parseReader(r).getAsJsonObject());
        }
    }

    private static Set<String> ids(String folder) throws IOException {
        try (Stream<Path> files = Files.list(DATA.resolve(folder))) {
            return files.map(p -> p.getFileName().toString().replace(".json", "")).collect(Collectors.toSet());
        }
    }

    @Test
    void rolesWorkInRealBuildingsAndExpeditionsGoToRealBosses() throws IOException {
        ClanNpcSettings s = settings();
        Set<String> modules = ids("kingdom_modules");
        Set<String> dungeons = ids("kingdom_dungeons");
        assertTrue(s.roles().size() >= 10);
        for (ClanNpcSettings.Role r : s.roles().values()) {
            assertTrue(modules.contains(r.building()), r.id() + " works in " + r.building());
            if (!r.boosts().isEmpty()) assertTrue(modules.contains(r.boosts()), r.id() + " boosts " + r.boosts());
            assertFalse(r.job().isEmpty(), r.id() + " has no job line");
        }
        assertFalse(s.roles().get("steward").slot());
        assertEquals(0, s.roles().get("steward").hire());
        assertFalse(s.expeditions().isEmpty());
        for (ClanNpcSettings.Expedition e : s.expeditions()) {
            assertTrue(dungeons.contains(e.boss()), "expedition boss " + e.boss());
            assertTrue(e.hours() > 0);
            assertFalse(e.loot().isEmpty());
            // every expedition has a flag on the painted map, inside it and away from the kingdom in the middle
            assertTrue(e.onMap() && e.mapX() <= 1 && e.mapY() <= 1, "expedition " + e.boss() + " map spot");
            assertTrue(Math.hypot(e.mapX() - 0.5, e.mapY() - 0.57) > 0.1, "expedition " + e.boss() + " flag on top of the kingdom");
        }
        // two flags never sit on the same spot
        for (ClanNpcSettings.Expedition a : s.expeditions()) {
            for (ClanNpcSettings.Expedition b : s.expeditions()) {
                if (a != b) assertTrue(Math.hypot(a.mapX() - b.mapX(), a.mapY() - b.mapY()) > 0.08, a.boss() + " and " + b.boss() + " overlap");
            }
        }
        assertNotNull(s.expedition("naga"));
        assertNull(s.expedition("nobody"));
    }

    @Test
    void hiringRules() throws IOException {
        ClanNpcSettings s = settings();
        java.util.function.Function<String, String> name = m -> m;
        assertNull(s.hireProblem("farmer", 1, 0, 0, 1, 1000, name));
        assertTrue(s.hireProblem("farmer", 0, 0, 0, 1, 1000, name).contains("Build"));
        assertTrue(s.hireProblem("farmer", 1, 1, 1, 6, 1000, name).contains("already"));
        assertTrue(s.hireProblem("guard", 1, 1, 1, 1, 1000, name).contains("slots"));
        assertNull(s.hireProblem("guard", 1, 2, 2, 6, 1000, name));
        assertTrue(s.hireProblem("guard", 1, 3, 3, 6, 1000, name).contains("already"));
        assertTrue(s.hireProblem("farmer", 1, 0, 0, 1, 10, name).contains("costs"));
        assertTrue(s.hireProblem("steward", 1, 0, 0, 1, 1000, name).contains("comes with"));
        assertNotNull(s.hireProblem("dragon", 1, 0, 0, 1, 1000, name));
    }

    @Test
    void wagesArePausedInQuietWeeksAndStopWhenUnpaid() {
        assertEquals(45, ClanNpcSettings.wageDue(100, 45, true));
        assertEquals(0, ClanNpcSettings.wageDue(100, 45, false));
        assertEquals(-1, ClanNpcSettings.wageDue(10, 45, true));
        assertEquals(0, ClanNpcSettings.wageDue(10, 0, true));
    }

    @Test
    void weeksStartOnMonday() {
        // 2026-12-14 is a Monday, 2026-12-13 a Sunday (UTC)
        long monday = java.time.LocalDate.of(2026, 12, 14).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
        long sunday = monday - 1;
        long nextSunday = monday + 7 * 86_400_000L - 1;
        assertEquals(ClanNpcSettings.weekOf(sunday) + 1, ClanNpcSettings.weekOf(monday));
        assertEquals(ClanNpcSettings.weekOf(monday), ClanNpcSettings.weekOf(nextSunday));
    }

    @Test
    void merchantPaysForLootRoundedDown() throws IOException {
        ClanNpcSettings s = settings();
        assertEquals(10, s.sellValue("minecraft:ender_pearl", 2));
        assertEquals(0, s.sellValue("minecraft:rotten_flesh", 3));
        assertEquals(1, s.sellValue("minecraft:rotten_flesh", 4));
        assertEquals(0, s.sellValue("minecraft:diamond", 64));
    }

    @Test
    void trainingGetsSlowerPerLevelAndFasterWithGroundsAndTrainer() throws IOException {
        ClanNpcSettings.Training t = settings().training();
        assertEquals(20, t.minutes(1, false, false));
        assertEquals(40, t.minutes(2, false, false));
        assertEquals(10, t.minutes(1, true, false));
        assertEquals(5, t.minutes(1, true, true));
        assertEquals(1.0, t.health(1), 1e-9);
        assertEquals(1.4, t.health(3), 1e-9);
        assertEquals(300, t.coins(3));
        assertTrue(t.empoweredLevel() <= t.maxLevel());
    }
}
