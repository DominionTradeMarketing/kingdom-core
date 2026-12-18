package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class LevelSettingsTest {
    private static LevelSettings shipped() throws Exception {
        Path file = Path.of("src/main/resources/data/kingdom_core/kingdom_settings/levels.json");
        return LevelSettings.fromJson("levels", JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    @Test
    void shippedFileParses() throws Exception {
        LevelSettings s = shipped();
        assertEquals(12, s.milestones().size());
        assertEquals(10, s.powerLevel("second_wind"));
        assertEquals(40, s.powerLevel("heroic_leap"));
        assertEquals(-1, s.powerLevel("nope"));
    }

    @Test
    void ranksPickedByThePerson() throws Exception {
        LevelSettings s = shipped();
        assertEquals(7, s.ranks().size());
        assertEquals("Wanderer", s.rank(1).name());
        assertEquals("Wanderer", s.rank(9).name());
        assertEquals("Adventurer", s.rank(10).name());
        assertEquals("Veteran", s.rank(29).name());
        assertEquals("Champion", s.rank(30).name());
        assertEquals("Hero", s.rank(49).name());
        assertEquals("Legend", s.rank(50).name());
        assertEquals("Legend", s.rank(59).name());
        assertEquals("Mythic", s.rank(60).name()); // Act 2 cap (person 2026-12-18: 6 bosses + final, cap Lv 60)
        assertEquals("Mythic", s.rank(120).name());
        assertEquals(0xFFD84A, s.rank(50).color());
        assertThrows(IllegalArgumentException.class, () -> LevelSettings.fromJson("bad",
                JsonParser.parseString("{\"ranks\":[{\"from\":1,\"name\":\"X\",\"color\":\"red\"}]}").getAsJsonObject()));
    }

    @Test
    void curveGrowsAndFlattens() throws Exception {
        LevelSettings s = shipped();
        assertEquals(150, s.need(1));
        assertEquals(200, s.need(2));
        assertEquals(s.xpMax(), s.need(1000));
        assertEquals(s.need(1) + s.need(2), s.total(3));
        // pace targets (Draft): level 10 is an evening, level 50 a long goal
        assertTrue(s.total(10) < 4000, "level 10 needs " + s.total(10));
        assertTrue(s.total(50) > 50000, "level 50 needs " + s.total(50));
        // ~25 hours to the Snow Queen at Lv 45 (person 2026-12-18): about 2.5x the old 10-hour curve
        assertTrue(s.total(45) > 120000 && s.total(45) < 150000, "level 45 needs " + s.total(45));
        assertTrue(s.need(11) > s.need(10) + s.xpStep(), "late levels climb faster");
    }

    @Test
    void statsGrowUpToTheCap() throws Exception {
        LevelSettings s = shipped();
        assertEquals(1.0, s.damageMultiplier(1), 1e-9);
        assertEquals(1.2, s.damageMultiplier(11), 1e-9);
        assertTrue(s.damageMultiplier(60) > s.damageMultiplier(50), "stats keep growing to the Act 2 cap");
        assertEquals(s.damageMultiplier(60), s.damageMultiplier(80), 1e-9);
        assertEquals(0.0, s.speedBonus(1), 1e-9);
        assertTrue(s.speedBonus(50) > 0.25 && s.speedBonus(50) < 0.35, "speed at 50: " + s.speedBonus(50));
        assertTrue(s.speedBonus(60) < 0.4, "speed at 60: " + s.speedBonus(60));
        assertEquals(s.speedBonus(60), s.speedBonus(90), 1e-9);
        assertEquals(0, s.bonusHearts(4));
        assertEquals(1, s.bonusHearts(5));
        assertEquals(12, s.bonusHearts(99));
    }

    @Test
    void powersUnlockAtTheirMilestone() throws Exception {
        LevelSettings s = shipped();
        assertFalse(s.hasPower(9, "second_wind"));
        assertTrue(s.hasPower(10, "second_wind"));
        assertTrue(s.hasPower(50, "gold_aura"));
        assertNotNull(s.milestone(5));
        assertNull(s.milestone(6));
        assertEquals(10, s.nextMilestone(5).level());
        assertEquals(55, s.nextMilestone(50).level());
        assertNull(s.nextMilestone(60));
        for (LevelSettings.Milestone m : s.milestones()) {
            assertFalse(m.desc().isBlank(), m.name());
            assertTrue(m.weapon().isEmpty() || java.util.Set.of("uncommon", "rare", "epic", "legendary").contains(m.weapon()), m.weapon());
        }
    }

    @Test
    void ringsRecommendLevels() throws Exception {
        LevelSettings s = shipped();
        assertEquals(1, s.ringLevel(0));
        assertEquals(10, s.ringLevel(2));
        assertEquals(40, s.ringLevel(9));
        assertEquals(1, s.tierFor(1));
        assertEquals(2, s.tierFor(15));
        assertEquals(5, s.tierFor(60));
    }

    @Test
    void unknownPowerIsRejected() {
        var json = JsonParser.parseString("{\"milestones\":[{\"level\":5,\"name\":\"x\",\"power\":\"fly\"}]}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> LevelSettings.fromJson("levels", json));
    }
}
